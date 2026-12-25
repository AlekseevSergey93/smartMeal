package org.smart.meal.catalog;

import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.IngredientRepository;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeIngredient;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.catalog.domain.RecipeSpecifications;
import org.smart.meal.catalog.domain.RecipeStep;
import org.smart.meal.catalog.domain.RecipeText;
import org.smart.meal.catalog.domain.ReferenceNames;
import org.smart.meal.i18n.AppLocale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.smart.meal.catalog.domain.ReferenceNames.Type;

/**
 * Read API of the catalog. Texts are returned in the requested locale with fallback to EN and then
 * to the source language; the actual locale of the texts is part of each response.
 */
@Service
@Transactional(readOnly = true)
public class RecipeQueryService {

    private static final String MEDIA_PREFIX = "/media/";

    private final RecipeRepository recipes;
    private final IngredientRepository ingredients;
    private final ReferenceNames referenceNames;
    private final NamedParameterJdbcTemplate jdbc;

    public RecipeQueryService(RecipeRepository recipes, IngredientRepository ingredients, ReferenceNames referenceNames,
                              NamedParameterJdbcTemplate jdbc) {
        this.recipes = recipes;
        this.ingredients = ingredients;
        this.referenceNames = referenceNames;
        this.jdbc = jdbc;
    }

    public PageResponse<RecipeSummary> search(RecipeSearchCriteria criteria, AppLocale locale, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        Page<Recipe> result = recipes.findAll(RecipeSpecifications.matching(criteria), pageRequest);
        var covers = covers(result.getContent());
        List<RecipeSummary> content = result.getContent().stream().map(r -> summary(r, locale, covers)).toList();
        return new PageResponse<>(content, result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages());
    }

    public RecipeDetails get(UUID id, AppLocale locale) {
        Recipe recipe = recipes.findById(id).orElseThrow(() -> new RecipeNotFoundException(id));
        AppLocale textLocale = recipe.displayLocale(locale);
        RecipeText text = recipe.text(textLocale).orElseThrow();
        var cover = covers(List.of(recipe)).get(id);
        return new RecipeDetails(
                recipe.getId(),
                recipe.getCode(),
                textLocale.code(),
                text.getTitle(),
                text.getDescription(),
                localized(Type.CUISINE, recipe.getCuisine(), locale),
                localized(Type.MEAL_CATEGORY, recipe.getMealCategory(), locale),
                recipe.getCookTimeMin(),
                recipe.getDifficulty(),
                recipe.getServings(),
                mediaUrl(cover == null ? recipe.getImagePath() : cover.path()),
                cover == null ? null : cover.credit(),
                nutrition(recipe),
                recipe.getSourceKcal(),
                localizedAll(Type.TAG, recipe.getTags(), Tag.class, locale),
                localizedAll(Type.EQUIPMENT, recipe.getEquipment(), Equipment.class, locale),
                recipe.getAllergens().isEmpty() ? EnumSet.noneOf(Allergen.class) : EnumSet.copyOf(recipe.getAllergens()),
                recipe.getStatus(),
                recipe.getSource(),
                recipe.getSourceUrl(),
                recipe.getDuplicateOf(),
                ingredientViews(recipe, locale, 1),
                recipe.getSteps().stream().map(s -> step(s, textLocale, recipe.sourceLocale())).toList());
    }

    /** Cards of the given recipes (unknown ids are skipped), in the order of the ids. */
    public List<RecipeSummary> summaries(Collection<UUID> ids, AppLocale locale) {
        Map<UUID, Recipe> byId = recipes.findAllById(ids).stream()
                .collect(Collectors.toMap(Recipe::getId, Function.identity()));
        var covers = covers(byId.values());
        return ids.stream().distinct().map(byId::get).filter(Objects::nonNull)
                .map(r -> summary(r, locale, covers)).toList();
    }

    /** Ingredients for the given number of portions. */
    public List<RecipeIngredientView> ingredients(UUID id, AppLocale locale, int servings) {
        Recipe recipe = recipes.findById(id).orElseThrow(() -> new RecipeNotFoundException(id));
        return ingredientViews(recipe, locale, servings);
    }

    public CatalogReferences references(AppLocale locale) {
        return new CatalogReferences(
                localizedAll(Type.CUISINE, Arrays.asList(Cuisine.values()), Cuisine.class, locale),
                localizedAll(Type.MEAL_CATEGORY, Arrays.asList(MealCategory.values()), MealCategory.class, locale),
                localizedAll(Type.TAG, Arrays.asList(Tag.values()), Tag.class, locale),
                localizedAll(Type.EQUIPMENT, Arrays.asList(Equipment.values()), Equipment.class, locale),
                localizedAll(Type.INGREDIENT_CATEGORY, Arrays.asList(IngredientCategory.values()),
                        IngredientCategory.class, locale));
    }

    private record Cover(UUID id, String path, PhotoCredit credit) {}

    // At most one extra query for a whole list. A native cover or a changed dish wins immediately.
    private Map<UUID,Cover> covers(Collection<Recipe> recipes) {
        var ids = recipes.stream().filter(r -> r.getImagePath() == null && r.getSourceImageUrl() == null)
                .map(Recipe::getId).toList();
        if (ids.isEmpty()) return Map.of();
        return jdbc.query("""
                SELECT c.recipe_id,c.image_path,c.candidate->>'title',c.candidate->>'page',
                    c.candidate->>'author',c.candidate->>'license',c.candidate->>'licenseUrl',c.candidate->>'provider'
                FROM catalog_cover_search c JOIN catalog_cover_recipe i ON i.id=c.recipe_id
                WHERE c.recipe_id IN (:ids) AND c.state='COMPLETED' AND i.fingerprint=c.fingerprint
                """, Map.of("ids", ids), (rs,n) -> new Cover(rs.getObject(1,UUID.class),rs.getString(2),
                new PhotoCredit(rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),
                        rs.getString(7),rs.getString(8))))
                .stream().collect(Collectors.toMap(Cover::id,Function.identity()));
    }

    private RecipeSummary summary(Recipe recipe, AppLocale locale, Map<UUID,Cover> covers) {
        var cover = covers.get(recipe.getId());
        AppLocale textLocale = recipe.displayLocale(locale);
        return new RecipeSummary(
                recipe.getId(),
                recipe.getCode(),
                textLocale.code(),
                recipe.text(textLocale).map(RecipeText::getTitle).orElse(recipe.getCode()),
                localized(Type.CUISINE, recipe.getCuisine(), locale),
                localized(Type.MEAL_CATEGORY, recipe.getMealCategory(), locale),
                recipe.getCookTimeMin(),
                recipe.getDifficulty(),
                recipe.getServings(),
                mediaUrl(cover == null ? recipe.getImagePath() : cover.path()),
                cover == null ? null : cover.credit(),
                nutrition(recipe),
                localizedAll(Type.TAG, recipe.getTags(), Tag.class, locale),
                recipe.getStatus());
    }

    private List<RecipeIngredientView> ingredientViews(Recipe recipe, AppLocale locale, int servings) {
        List<UUID> ids = recipe.getIngredients().stream()
                .map(RecipeIngredient::getIngredientId).filter(Objects::nonNull).distinct().toList();
        Map<UUID, Ingredient> byId = ingredients.findAllById(ids).stream()
                .collect(Collectors.toMap(Ingredient::getId, Function.identity()));
        BigDecimal portions = BigDecimal.valueOf(servings);

        return recipe.getIngredients().stream().map(line -> {
            Ingredient ingredient = line.getIngredientId() == null ? null : byId.get(line.getIngredientId());
            BigDecimal quantity = line.getQuantity() == null ? null
                    : line.getQuantity().multiply(portions)
                    .divide(BigDecimal.valueOf(recipe.getServings()), 2, RoundingMode.HALF_UP).stripTrailingZeros();
            BigDecimal grams = line.getGramsPerPortion() == null ? null
                    : line.getGramsPerPortion().multiply(portions).setScale(1, RoundingMode.HALF_UP);
            return new RecipeIngredientView(
                    ingredient == null ? null : ingredient.getCode(),
                    ingredient == null ? line.getName() : ingredient.name(locale),
                    quantity,
                    line.getUnit() == null ? null : line.getUnit().name(),
                    grams,
                    line.isToTaste(),
                    ingredient != null && ingredient.isStaple(),
                    line.getOriginalText());
        }).toList();
    }

    private static RecipeStepView step(RecipeStep step, AppLocale textLocale, AppLocale sourceLocale) {
        String text = step.text(textLocale).or(() -> step.text(sourceLocale)).orElse("");
        return new RecipeStepView(step.getNumber(), text, step.getDurationMin(), mediaUrl(step.getImagePath()));
    }

    private static PortionNutrition nutrition(Recipe recipe) {
        if (recipe.getKcalPortion() == null) {
            return null;
        }
        return new PortionNutrition(recipe.getKcalPortion(), recipe.getProteinPortion(), recipe.getFatPortion(),
                recipe.getCarbsPortion(), recipe.getFiberPortion());
    }

    private LocalizedCode localized(Type type, Enum<?> code, AppLocale locale) {
        return code == null ? null : new LocalizedCode(code.name(), referenceNames.name(type, code, locale));
    }

    private <E extends Enum<E>> List<LocalizedCode> localizedAll(Type type, Collection<E> codes, Class<E> enumType,
                                                                 AppLocale locale) {
        EnumSet<E> sorted = codes.isEmpty() ? EnumSet.noneOf(enumType) : EnumSet.copyOf(codes);
        return sorted.stream().map(c -> localized(type, c, locale)).toList();
    }

    private static String mediaUrl(String path) {
        return path == null ? null : MEDIA_PREFIX + path;
    }
}
