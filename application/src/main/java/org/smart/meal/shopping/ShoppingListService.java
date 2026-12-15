package org.smart.meal.shopping;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.IngredientMeasure;
import org.smart.meal.catalog.IngredientQueryService;
import org.smart.meal.catalog.PortionIngredientLine;
import org.smart.meal.catalog.RecipeIngredientQuery;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.planning.MealPlanSelected;
import org.smart.meal.shopping.domain.ConvenientQuantity;
import org.smart.meal.shopping.domain.ShoppingItem;
import org.smart.meal.shopping.domain.ShoppingList;
import org.smart.meal.shopping.domain.ShoppingListAggregator;
import org.smart.meal.shopping.domain.ShoppingListRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Collator;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Shopping lists of confirmed meal plans (docs/domain/shopping.md). */
@Service
@Transactional
public class ShoppingListService {

    private static final Logger log = LoggerFactory.getLogger(ShoppingListService.class);

    private final ShoppingListRepository lists;
    private final RecipeIngredientQuery recipeIngredients;
    private final IngredientQueryService ingredients;

    public ShoppingListService(ShoppingListRepository lists, RecipeIngredientQuery recipeIngredients,
                               IngredientQueryService ingredients) {
        this.lists = lists;
        this.recipeIngredients = recipeIngredients;
        this.ingredients = ingredients;
    }

    /**
     * Builds the list of a confirmed plan. Idempotent: the event is delivered at least once, a list that
     * already exists for the plan is left as it is (the unique {@code meal_plan_id} guards against races).
     */
    public void build(MealPlanSelected event) {
        if (lists.existsByMealPlanId(event.planId())) {
            log.info("Shopping list of meal plan {} already exists, event skipped", event.planId());
            return;
        }
        Map<UUID, BigDecimal> portionsByRecipe = new LinkedHashMap<>();
        for (MealPlanSelected.Meal meal : event.meals()) {
            portionsByRecipe.merge(meal.recipeId(), meal.portionMultiplier(), BigDecimal::add);
        }
        List<PortionIngredientLine> lines = recipeIngredients.portionLines(portionsByRecipe.keySet());
        List<ShoppingListAggregator.AggregatedItem> items = ShoppingListAggregator.aggregate(portionsByRecipe, lines);

        lists.save(new ShoppingList(event.planId(), event.userId(), event.startDate(), event.days(), items));
        log.info("Shopping list of meal plan {}: {} positions from {} recipes", event.planId(), items.size(),
                portionsByRecipe.size());
    }

    @Transactional(readOnly = true)
    public List<ShoppingListSummary> list(UUID userId, UUID mealPlanId) {
        List<ShoppingList> found = mealPlanId == null
                ? lists.findByUserIdOrderByCreatedAtDesc(userId)
                : lists.findByUserIdAndMealPlanId(userId, mealPlanId);
        return found.stream()
                .map(l -> new ShoppingListSummary(l.getId(), l.getMealPlanId(), l.getStartDate(), l.getDays(),
                        l.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public ShoppingListResponse get(UUID userId, UUID listId, AppLocale locale) {
        return view(load(userId, listId), locale);
    }

    /** Includes the position in the purchase or excludes it (staples too); returns the whole list. */
    public ShoppingListResponse setInclude(UUID userId, UUID listId, UUID itemId, boolean include, AppLocale locale) {
        ShoppingList list = load(userId, listId);
        ShoppingItem item = list.item(itemId)
                .orElseThrow(() -> new ShoppingListNotFoundException("Shopping list item not found: " + itemId));
        item.setInclude(include);
        return view(list, locale);
    }

    /** Positions of the list to be bought (staples included by the user too), in the order of the list. */
    @Transactional(readOnly = true)
    public List<PurchaseItem> purchaseItems(UUID userId, UUID listId, AppLocale locale) {
        ShoppingList list = load(userId, listId);
        Map<UUID, UUID> ingredientByItem = new HashMap<>();
        list.getItems().forEach(i -> ingredientByItem.put(i.getId(), i.getIngredientId()));
        ShoppingListResponse view = view(list, locale);
        return Stream.concat(view.items().stream(), view.staples().stream())
                .filter(ShoppingItemResponse::include)
                .map(i -> new PurchaseItem(i.id(), ingredientByItem.get(i.id()), i.name(), i.grams()))
                .toList();
    }

    // ------------------------------------------------------------------------------------------------

    private ShoppingList load(UUID userId, UUID listId) {
        return lists.findByIdAndUserId(listId, userId)
                .orElseThrow(() -> new ShoppingListNotFoundException("Shopping list not found: " + listId));
    }

    private ShoppingListResponse view(ShoppingList list, AppLocale locale) {
        List<UUID> ingredientIds = list.getItems().stream()
                .map(ShoppingItem::getIngredientId).filter(Objects::nonNull).toList();
        Map<UUID, IngredientMeasure> measures = ingredients.findMeasures(ingredientIds, locale).stream()
                .collect(Collectors.toMap(IngredientMeasure::id, Function.identity()));

        List<ShoppingItemResponse> all = list.getItems().stream()
                .map(item -> item(item, item.getIngredientId() == null ? null : measures.get(item.getIngredientId())))
                .sorted(order(locale))
                .toList();
        return new ShoppingListResponse(list.getId(), list.getMealPlanId(), list.getStartDate(), list.getDays(),
                list.getCreatedAt(),
                all.stream().filter(i -> !i.staple()).toList(),
                all.stream().filter(ShoppingItemResponse::staple).toList());
    }

    private static ShoppingItemResponse item(ShoppingItem item, IngredientMeasure measure) {
        Optional<ConvenientQuantity> quantity = ConvenientQuantity.of(item.getTotalGrams(), measure);
        return new ShoppingItemResponse(
                item.getId(),
                measure == null ? null : measure.code(),
                measure == null ? item.getName() : measure.name(),
                measure == null ? null : measure.category(),
                quantity.map(ConvenientQuantity::value).orElse(null),
                quantity.map(ConvenientQuantity::unit).orElse(null),
                item.getTotalGrams(),
                item.isAmountIncomplete(),
                item.isStaple(),
                item.isInclude());
    }

    /** Store section (ingredient category, unmatched last), then name in the order of the locale. */
    private static Comparator<ShoppingItemResponse> order(AppLocale locale) {
        Collator collator = Collator.getInstance(Locale.forLanguageTag(locale.code()));
        return Comparator.comparing(ShoppingItemResponse::category, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ShoppingItemResponse::name, collator)
                .thenComparing(ShoppingItemResponse::id);
    }
}
