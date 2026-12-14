package org.smart.meal.catalog;

import org.smart.meal.catalog.domain.Ingredient;
import org.smart.meal.catalog.domain.IngredientRepository;
import org.smart.meal.catalog.importer.IngredientMatcher;
import org.smart.meal.i18n.AppLocale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Lookup and search of canonical ingredients (e.g. for user exclusions). */
@Service
@Transactional(readOnly = true)
public class IngredientQueryService {

    private final IngredientRepository ingredients;

    public IngredientQueryService(IngredientRepository ingredients) {
        this.ingredients = ingredients;
    }

    /**
     * Ingredients whose code, name in any locale or alias contains {@code query} (case-insensitive),
     * ordered by code; a blank query returns all ingredients. Names are in the requested locale.
     */
    public PageResponse<IngredientRef> search(String query, AppLocale locale, int page, int size) {
        String pattern = query == null || query.isBlank() ? "%" : "%" + escapeLike(query.strip()) + "%";
        Page<Ingredient> result = ingredients.search(pattern, PageRequest.of(page, size));
        return new PageResponse<>(refs(result.getContent(), locale), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    /** Ingredients with the given codes; unknown codes are skipped. */
    public List<IngredientRef> findByCodes(Collection<String> codes, AppLocale locale) {
        if (codes.isEmpty()) {
            return List.of();
        }
        return refs(ingredients.findByCodeIn(codes), locale);
    }

    /** Ingredients with the given ids; unknown ids are skipped. */
    public List<IngredientRef> findByIds(Collection<UUID> ids, AppLocale locale) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return refs(ingredients.findAllById(ids), locale);
    }

    /** Ingredients with their measures (unit, piece weight, density), names in the requested locale. */
    public List<IngredientMeasure> findMeasures(Collection<UUID> ids, AppLocale locale) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return ingredients.findAllById(ids).stream()
                .map(i -> new IngredientMeasure(i.getId(), i.getCode(), i.name(locale), i.getCategory(),
                        i.getBaseUnit(), i.getGramsPerPiece(), i.getDensityGPerMl(), i.isStaple()))
                .toList();
    }

    /**
     * Snapshot of the whole ingredient dictionary for matching free texts; names of the matched ingredients
     * are in {@code displayLocale}.
     */
    public IngredientNameMatcher nameMatcher(AppLocale displayLocale) {
        IngredientMatcher matcher = new IngredientMatcher(ingredients.findAll());
        return (text, locale) -> matcher.matchWithCoverage(text, locale)
                .map(m -> new IngredientNameMatch(
                        new IngredientRef(m.ingredient().getId(), m.ingredient().getCode(),
                                m.ingredient().name(displayLocale)),
                        m.coverage()));
    }

    private static List<IngredientRef> refs(List<Ingredient> found, AppLocale locale) {
        return found.stream()
                .map(i -> new IngredientRef(i.getId(), i.getCode(), i.name(locale)))
                .sorted(Comparator.comparing(IngredientRef::code))
                .toList();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
