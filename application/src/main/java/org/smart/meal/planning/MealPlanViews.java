package org.smart.meal.planning;

import org.smart.meal.catalog.RecipeQueryService;
import org.smart.meal.catalog.RecipeSummary;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.planning.domain.DayVariant;
import org.smart.meal.planning.domain.MealPlan;
import org.smart.meal.planning.domain.PlannedMeal;
import org.smart.meal.planning.generator.DayEvaluator;
import org.smart.meal.planning.generator.Macros;
import org.smart.meal.planning.infrastructure.MealCostEstimator;
import org.smart.meal.planning.infrastructure.PlanningProperties;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Assembles responses: recipe cards in the requested locale, scaled nutrition, costs, remaining target. */
class MealPlanViews {

    private final RecipeQueryService recipes;
    private final MealCostEstimator costs;
    private final PlanningProperties properties;
    private final DayEvaluator evaluator;

    MealPlanViews(RecipeQueryService recipes, MealCostEstimator costs, PlanningProperties properties,
                  DayEvaluator evaluator) {
        this.recipes = recipes;
        this.costs = costs;
        this.properties = properties;
        this.evaluator = evaluator;
    }

    MealPlanResponse plan(MealPlan plan, AppLocale locale) {
        Context context = context(plan.getVariants().stream().flatMap(v -> v.getMeals().stream()).toList(), locale);

        List<DayResponse> days = new ArrayList<>(plan.getDays());
        for (int dayNo = 1; dayNo <= plan.getDays(); dayNo++) {
            List<VariantResponse> variants = plan.variantsOf(dayNo).stream()
                    .map(v -> variant(plan, v, context)).toList();
            days.add(new DayResponse(dayNo, plan.date(dayNo), variants));
        }

        BigDecimal selectedCost = BigDecimal.ZERO;
        for (int dayNo = 1; dayNo <= plan.getDays() && selectedCost != null; dayNo++) {
            BigDecimal dayCost = plan.selectedVariant(dayNo).map(DayVariant::getEstCostEur).orElse(null);
            selectedCost = dayCost == null ? null : selectedCost.add(dayCost);
        }
        BigDecimal remainingBudget = selectedCost == null || plan.getBudgetEur() == null ? null
                : plan.getBudgetEur().subtract(selectedCost);

        List<PlanningProperties.SlotShare> shares = properties.slotsFor(plan.getMealsPerDay());
        List<SlotView> slots = IntStream.range(0, shares.size())
                .mapToObj(i -> new SlotView(i + 1, shares.get(i).slot(), shares.get(i).share())).toList();

        return new MealPlanResponse(plan.getId(), plan.getStatus(), plan.getStartDate(), plan.getDays(),
                plan.getMealsPerDay(), plan.target(), plan.getBudgetEur(), Set.copyOf(plan.getCuisines()), slots, days,
                selectedCost, remainingBudget, plan.getCreatedAt(), plan.getConfirmedAt());
    }

    VariantResponse variant(MealPlan plan, DayVariant variant, AppLocale locale) {
        return variant(plan, variant, context(variant.getMeals(), locale));
    }

    static NutritionAmounts amounts(Macros macros) {
        return new NutritionAmounts(round(macros.kcal()), round(macros.protein()), round(macros.fat()),
                round(macros.carbs()));
    }

    private VariantResponse variant(MealPlan plan, DayVariant variant, Context context) {
        Macros totals = new Macros(variant.getTotalKcal().doubleValue(), variant.getTotalProtein().doubleValue(),
                variant.getTotalFat().doubleValue(), variant.getTotalCarbs().doubleValue());
        Macros target = Macros.of(plan.target());
        List<PlannedMealResponse> meals = variant.getMeals().stream().map(meal -> meal(meal, context)).toList();
        return new VariantResponse(variant.getDayNo(), variant.getVariantNo(), variant.isManual(), variant.isSelected(),
                variant.getScore(), evaluator.withinTolerance(totals, target), amounts(totals),
                amounts(target.minus(totals)), variant.getEstCostEur(), meals);
    }

    private static PlannedMealResponse meal(PlannedMeal meal, Context context) {
        RecipeSummary recipe = context.summaries.get(meal.getRecipeId());
        double multiplier = meal.getPortionMultiplier().doubleValue();
        NutritionAmounts nutrition = recipe == null || recipe.nutrition() == null ? null
                : amounts(Macros.of(recipe.nutrition()).scale(multiplier));
        BigDecimal portionCost = context.costs.get(meal.getRecipeId());
        BigDecimal cost = portionCost == null ? null
                : portionCost.multiply(meal.getPortionMultiplier()).setScale(2, RoundingMode.HALF_UP);
        return new PlannedMealResponse(meal.getMealNo(), meal.getSlot(), meal.getPortionMultiplier(), nutrition, cost,
                recipe);
    }

    private Context context(List<PlannedMeal> meals, AppLocale locale) {
        List<UUID> ids = meals.stream().map(PlannedMeal::getRecipeId).distinct().toList();
        Map<UUID, RecipeSummary> summaries = recipes.summaries(ids, locale).stream()
                .collect(Collectors.toMap(RecipeSummary::id, Function.identity()));
        return new Context(summaries, costs.portionCosts(ids));
    }

    private static BigDecimal round(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP);
    }

    private record Context(Map<UUID, RecipeSummary> summaries, Map<UUID, BigDecimal> costs) {
    }
}
