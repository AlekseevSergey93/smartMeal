package org.smart.meal.planning;

import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.catalog.PortionNutrition;
import org.smart.meal.catalog.RecipeCandidate;
import org.smart.meal.catalog.RecipeCandidateFilter;
import org.smart.meal.catalog.RecipeCandidateQuery;
import org.smart.meal.catalog.RecipeQueryService;
import org.smart.meal.catalog.RecipeSummary;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.identity.UserPlanningProfile;
import org.smart.meal.identity.UserPlanningQuery;
import org.smart.meal.nutrition.NutritionTarget;
import org.smart.meal.planning.domain.DayVariant;
import org.smart.meal.planning.domain.MealPlan;
import org.smart.meal.planning.domain.MealPlanRepository;
import org.smart.meal.planning.domain.PlannedMeal;
import org.smart.meal.planning.domain.RecipeUse;
import org.smart.meal.planning.generator.DayCost;
import org.smart.meal.planning.generator.DayEvaluator;
import org.smart.meal.planning.generator.GeneratedDay;
import org.smart.meal.planning.generator.GeneratedVariant;
import org.smart.meal.planning.generator.GenerationInput;
import org.smart.meal.planning.generator.Macros;
import org.smart.meal.planning.generator.MealChoice;
import org.smart.meal.planning.generator.MealSpec;
import org.smart.meal.planning.generator.MenuGenerator;
import org.smart.meal.planning.generator.PlannerRecipe;
import org.smart.meal.planning.generator.PortionFitter;
import org.smart.meal.planning.infrastructure.MealCostEstimator;
import org.smart.meal.planning.infrastructure.PlanningProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Meal plans of a user: generation, variant selection, meal replacement, manual day assembly and
 * confirmation (docs/domain/meal-planning.md).
 * <p>
 * Restrictions (allergies, excluded ingredients and their categories) are read from the current
 * profile on every action, so a restriction added after the generation applies to replacements too.
 */
@Service
@Transactional
public class MealPlanService {

    private static final Set<Integer> ALLOWED_DAYS = Set.of(1, 3, 7);
    private static final int MAX_ALTERNATIVES = 50;
    /** Lower bound of the reference cost in the replacement distance, EUR. */
    private static final double MIN_REFERENCE_COST = 0.5;

    private final MealPlanRepository plans;
    private final UserPlanningQuery users;
    private final RecipeCandidateQuery candidateQuery;
    private final RecipeQueryService recipes;
    private final MenuGenerator generator;
    private final MealCostEstimator costs;
    private final PlanningProperties properties;
    private final ApplicationEventPublisher events;
    private final MealPlanViews views;
    private final PortionFitter fitter;
    private final DayEvaluator evaluator;

    public MealPlanService(MealPlanRepository plans, UserPlanningQuery users, RecipeCandidateQuery candidateQuery,
                           RecipeQueryService recipes, MenuGenerator generator, MealCostEstimator costs,
                           PlanningProperties properties, ApplicationEventPublisher events) {
        this.plans = plans;
        this.users = users;
        this.candidateQuery = candidateQuery;
        this.recipes = recipes;
        this.generator = generator;
        this.costs = costs;
        this.properties = properties;
        this.events = events;
        this.fitter = new PortionFitter(properties.portion());
        this.evaluator = new DayEvaluator(properties.weights(), properties.tolerance());
        this.views = new MealPlanViews(recipes, costs, properties, evaluator);
    }

    /** Generates up to {@code variantsPerDay} variants per day and stores the plan as {@code DRAFT}. */
    public MealPlanResponse generate(UUID userId, GenerateMealPlanRequest request, AppLocale locale) {
        UserPlanningProfile profile = users.get(userId);
        if (!ALLOWED_DAYS.contains(request.days())) {
            throw new InvalidMealPlanException("days must be 1, 3 or 7");
        }
        LocalDate startDate = request.startDate() != null ? request.startDate() : LocalDate.now();
        int mealsPerDay = request.mealsPerDay() != null ? request.mealsPerDay() : profile.mealsPerDay();
        NutritionTarget target = request.target() != null ? toTarget(request.target())
                : profile.target().orElseThrow(() -> new InvalidMealPlanException(
                "Daily target is not set: fill in the profile or pass the target"));
        Set<Cuisine> cuisines = request.cuisines() != null ? request.cuisines() : profile.cuisines();

        List<MealSpec> meals = mealSpecs(mealsPerDay);
        Set<MealCategory> categories = meals.stream().flatMap(m -> m.categories().stream())
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(MealCategory.class)));
        List<RecipeCandidate> candidates = candidates(profile, cuisines, categories, Set.of());
        if (candidates.isEmpty()) {
            throw new MealPlanGenerationException("No available recipe matches the restrictions and cuisines");
        }
        Map<UUID, BigDecimal> portionCosts = costs.portionCosts(ids(candidates));
        List<PlannerRecipe> plannerRecipes = candidates.stream().map(c -> new PlannerRecipe(c.id(), c.category(),
                Macros.of(c.nutrition()), toDouble(portionCosts.get(c.id())))).toList();
        Double dayBudget = request.budgetEur() == null ? null : request.budgetEur().doubleValue() / request.days();

        // The runtime image omits jdk.random, which provides the Java 21 default generator.
        List<GeneratedDay> generated = generator.generate(new GenerationInput(startDate, request.days(), meals,
                Macros.of(target), dayBudget, plannerRecipes,
                confirmedUses(userId, startDate, startDate.plusDays(request.days() - 1L)),
                new SplittableRandom()));

        MealPlan plan = MealPlan.draft(userId, startDate, request.days(), mealsPerDay, target, request.budgetEur(),
                cuisines);
        for (GeneratedDay day : generated) {
            for (GeneratedVariant generatedVariant : day.variants()) {
                DayVariant variant = plan.addVariant(day.dayNo(), false);
                for (MealChoice meal : generatedVariant.meals()) {
                    variant.setMeal(meal.mealNo(), meal.slot(), meal.recipeId(), meal.portionMultiplier());
                }
                Macros totals = generatedVariant.totals();
                variant.applyTotals(round(totals.kcal()), round(totals.protein()), round(totals.fat()),
                        round(totals.carbs()), money(generatedVariant.cost()), score(generatedVariant.score()));
            }
        }
        plans.save(plan);
        return views.plan(plan, locale);
    }

    @Transactional(readOnly = true)
    public List<MealPlanSummary> list(UUID userId) {
        return plans.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(p -> new MealPlanSummary(p.getId(), p.getStatus(), p.getStartDate(), p.getDays(),
                        p.getMealsPerDay(), p.getCreatedAt(), p.getConfirmedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public MealPlanResponse get(UUID userId, UUID planId, AppLocale locale) {
        return views.plan(load(userId, planId), locale);
    }

    public MealPlanResponse selectVariant(UUID userId, UUID planId, int dayNo, int variantNo, AppLocale locale) {
        MealPlan plan = load(userId, planId);
        plan.ensureDraft();
        DayVariant variant = variant(plan, dayNo, variantNo);
        if (!variant.isSelected()) {
            plan.unselectDay(dayNo);
            plans.flush();
            variant.select();
        }
        return views.plan(plan, locale);
    }

    /** Adds an empty, selected variant to the day: manual assembly from recipe cards. */
    public VariantResponse addManualVariant(UUID userId, UUID planId, int dayNo, AppLocale locale) {
        MealPlan plan = load(userId, planId);
        plan.ensureDraft();
        checkDay(plan, dayNo);
        plan.unselectDay(dayNo);
        plans.flush();
        DayVariant variant = plan.addVariant(dayNo, true);
        variant.select();
        recalculate(plan, variant, userId);
        return views.variant(plan, variant, locale);
    }

    /**
     * Replacement candidates: recipes of the same slot not yet in the variant and not planned within the
     * repeat interval, closest to the replaced meal by kcal, macros and cost (to the slot target for an
     * empty position). The portion multiplier is fitted to the replaced meal's kcal.
     */
    @Transactional(readOnly = true)
    public List<AlternativeResponse> alternatives(UUID userId, UUID planId, int dayNo, int variantNo, int mealNo,
                                                  Integer limit, AppLocale locale) {
        MealPlan plan = load(userId, planId);
        DayVariant variant = variant(plan, dayNo, variantNo);
        MealSpec spec = mealSpec(plan, mealNo);
        int size = limit == null ? properties.alternativesLimit() : Math.max(1, Math.min(limit, MAX_ALTERNATIVES));

        Macros reference = referenceMacros(plan, variant, spec);
        Double referenceCost = variant.meal(mealNo).map(m -> scaledCost(m.getRecipeId(), m.getPortionMultiplier()))
                .orElse(null);
        Set<UUID> excluded = variant.getMeals().stream().map(PlannedMeal::getRecipeId).collect(Collectors.toSet());
        Map<UUID, Set<LocalDate>> uses = uses(plan, dayNo, userId);
        LocalDate date = plan.date(dayNo);

        List<RecipeCandidate> candidates = candidates(users.get(userId), plan.getCuisines(), spec.categories(), Set.of())
                .stream()
                .filter(c -> !excluded.contains(c.id()) && !recentlyUsed(c.id(), date, uses))
                .toList();
        Map<UUID, BigDecimal> portionCosts = costs.portionCosts(ids(candidates));

        record Scored(RecipeCandidate candidate, double multiplier, double distance) {
        }
        List<Scored> best = new ArrayList<>();
        for (RecipeCandidate candidate : candidates) {
            Macros portion = Macros.of(candidate.nutrition());
            double multiplier = fitter.fit(portion.kcal(), reference.kcal());
            if (!evaluator.slotKcalFits(portion.kcal() * multiplier, reference.kcal())) {
                continue;
            }
            double distance = evaluator.score(portion.scale(multiplier), reference, null, null, 0);
            BigDecimal cost = portionCosts.get(candidate.id());
            if (cost != null && referenceCost != null) {
                distance += properties.weights().budget() * Math.abs(cost.doubleValue() * multiplier - referenceCost)
                        / Math.max(referenceCost, MIN_REFERENCE_COST);
            }
            best.add(new Scored(candidate, multiplier, distance));
        }
        best.sort(Comparator.comparingDouble(Scored::distance).thenComparing(s -> s.candidate().id()));
        List<Scored> top = best.subList(0, Math.min(size, best.size()));

        Map<UUID, RecipeSummary> summaries = recipes.summaries(top.stream().map(s -> s.candidate().id()).toList(),
                locale).stream().collect(Collectors.toMap(RecipeSummary::id, Function.identity()));
        return top.stream().map(s -> {
            BigDecimal multiplier = PortionFitter.toDecimal(s.multiplier());
            BigDecimal cost = portionCosts.get(s.candidate().id());
            return new AlternativeResponse(multiplier,
                    MealPlanViews.amounts(Macros.of(s.candidate().nutrition()).scale(s.multiplier())),
                    cost == null ? null : money(cost.doubleValue() * s.multiplier()),
                    score(s.distance()),
                    summaries.get(s.candidate().id()));
        }).toList();
    }

    /**
     * Puts a recipe into a meal position (replacement or manual assembly). The recipe must be plannable
     * (active, canonical, matching the user's restrictions) and fit the slot's meal categories; the
     * plan's cuisines and the repeat interval are not enforced for an explicit choice.
     */
    public VariantResponse setMeal(UUID userId, UUID planId, int dayNo, int variantNo, int mealNo,
                                   SetMealRequest request, AppLocale locale) {
        MealPlan plan = load(userId, planId);
        plan.ensureDraft();
        DayVariant variant = variant(plan, dayNo, variantNo);
        MealSpec spec = mealSpec(plan, mealNo);

        RecipeCandidate candidate = candidates(users.get(userId), Set.of(), spec.categories(),
                Set.of(request.recipeId())).stream().findFirst()
                .orElseThrow(() -> new InvalidMealPlanException("Recipe " + request.recipeId()
                        + " cannot be planned for " + spec.slot()
                        + ": check ingredient availability, recipe status, meal slot and restrictions"));

        BigDecimal multiplier;
        if (request.portionMultiplier() != null) {
            if (!fitter.allowed(request.portionMultiplier())) {
                throw new InvalidMealPlanException("portionMultiplier must be within " + properties.portion().min()
                        + ".." + properties.portion().max());
            }
            multiplier = request.portionMultiplier().setScale(2, RoundingMode.HALF_UP);
        } else {
            Macros reference = referenceMacros(plan, variant, spec);
            multiplier = PortionFitter.toDecimal(fitter.fit(candidate.nutrition().kcal().doubleValue(),
                    reference.kcal()));
        }
        variant.setMeal(mealNo, spec.slot(), candidate.id(), multiplier);
        recalculate(plan, variant, userId);
        return views.variant(plan, variant, locale);
    }

    public VariantResponse removeMeal(UUID userId, UUID planId, int dayNo, int variantNo, int mealNo,
                                      AppLocale locale) {
        MealPlan plan = load(userId, planId);
        plan.ensureDraft();
        DayVariant variant = variant(plan, dayNo, variantNo);
        mealSpec(plan, mealNo);
        variant.removeMeal(mealNo);
        recalculate(plan, variant, userId);
        return views.variant(plan, variant, locale);
    }

    /**
     * Confirms the plan: every day needs a selected, fully filled variant. Publishes
     * {@link MealPlanSelected} in the same transaction (event publication registry).
     */
    public MealPlanResponse confirm(UUID userId, UUID planId, AppLocale locale) {
        MealPlan plan = load(userId, planId);
        plan.confirm();
        List<MealPlanSelected.Meal> meals = new ArrayList<>();
        for (int dayNo = 1; dayNo <= plan.getDays(); dayNo++) {
            DayVariant variant = plan.selectedVariant(dayNo).orElseThrow();
            for (PlannedMeal meal : variant.getMeals()) {
                meals.add(new MealPlanSelected.Meal(plan.date(dayNo), dayNo, meal.getMealNo(), meal.getSlot(),
                        meal.getRecipeId(), meal.getPortionMultiplier()));
            }
        }
        events.publishEvent(new MealPlanSelected(plan.getId(), userId, plan.getStartDate(), plan.getDays(), meals));
        return views.plan(plan, locale);
    }

    // ------------------------------------------------------------------------------------------------

    private MealPlan load(UUID userId, UUID planId) {
        return plans.findByIdAndUserId(planId, userId).orElseThrow(() -> new MealPlanNotFoundException(planId));
    }

    private static void checkDay(MealPlan plan, int dayNo) {
        if (dayNo < 1 || dayNo > plan.getDays()) {
            throw new MealPlanNotFoundException("Day " + dayNo + " not found in meal plan " + plan.getId());
        }
    }

    private static DayVariant variant(MealPlan plan, int dayNo, int variantNo) {
        checkDay(plan, dayNo);
        return plan.variant(dayNo, variantNo).orElseThrow(() -> new MealPlanNotFoundException(
                "Variant " + variantNo + " of day " + dayNo + " not found in meal plan " + plan.getId()));
    }

    private MealSpec mealSpec(MealPlan plan, int mealNo) {
        if (mealNo < 1 || mealNo > plan.getMealsPerDay()) {
            throw new MealPlanNotFoundException("Meal " + mealNo + " not found in meal plan " + plan.getId());
        }
        return mealSpecs(plan.getMealsPerDay()).get(mealNo - 1);
    }

    private List<MealSpec> mealSpecs(int mealsPerDay) {
        List<PlanningProperties.SlotShare> shares = properties.slotsFor(mealsPerDay);
        return IntStream.range(0, shares.size()).mapToObj(i -> {
            PlanningProperties.SlotShare share = shares.get(i);
            return new MealSpec(i + 1, share.slot(), share.share().doubleValue(),
                    properties.slotCategories().get(share.slot()));
        }).toList();
    }

    private List<RecipeCandidate> candidates(UserPlanningProfile profile, Set<Cuisine> cuisines,
                                             Set<MealCategory> categories, Set<UUID> recipeIds) {
        return candidateQuery.find(new RecipeCandidateFilter(categories, cuisines, profile.allergies(),
                profile.excludedIngredientIds(), profile.excludedIngredientCategories(),
                properties.minAvailability(), recipeIds));
    }

    /** Nutrition of the meal currently in the position, or the slot target for an empty position. */
    private Macros referenceMacros(MealPlan plan, DayVariant variant, MealSpec spec) {
        return variant.meal(spec.mealNo())
                .flatMap(meal -> recipes.summaries(List.of(meal.getRecipeId()), AppLocale.BASE).stream()
                        .findFirst()
                        .filter(s -> s.nutrition() != null)
                        .map(s -> Macros.of(s.nutrition()).scale(meal.getPortionMultiplier().doubleValue())))
                .orElseGet(() -> spec.target(Macros.of(plan.target())));
    }

    private Double scaledCost(UUID recipeId, BigDecimal multiplier) {
        BigDecimal cost = costs.portionCosts(List.of(recipeId)).get(recipeId);
        return cost == null ? null : cost.doubleValue() * multiplier.doubleValue();
    }

    /** Recomputes the denormalized totals, cost and score of a variant after a change. */
    private void recalculate(MealPlan plan, DayVariant variant, UUID userId) {
        List<UUID> recipeIds = variant.getMeals().stream().map(PlannedMeal::getRecipeId).toList();
        Map<UUID, PortionNutrition> nutrition = new HashMap<>();
        recipes.summaries(recipeIds, AppLocale.BASE).forEach(s -> nutrition.put(s.id(), s.nutrition()));
        Map<UUID, BigDecimal> portionCosts = costs.portionCosts(recipeIds);

        Macros totals = Macros.ZERO;
        DayCost cost = DayCost.EMPTY;
        for (PlannedMeal meal : variant.getMeals()) {
            double multiplier = meal.getPortionMultiplier().doubleValue();
            PortionNutrition portion = nutrition.get(meal.getRecipeId());
            Macros portionMacros = portion == null ? Macros.ZERO : Macros.of(portion);
            totals = totals.plus(portionMacros.scale(multiplier));
            cost = cost.plus(toDouble(portionCosts.get(meal.getRecipeId())), portionMacros.kcal(), multiplier);
        }
        Double totalCost = variant.getMeals().isEmpty() ? null : cost.total();

        Map<UUID, Set<LocalDate>> uses = uses(plan, variant.getDayNo(), userId);
        LocalDate date = plan.date(variant.getDayNo());
        Set<UUID> seen = new HashSet<>();
        int repeats = 0;
        for (UUID recipeId : recipeIds) {
            if (!seen.add(recipeId) || recentlyUsed(recipeId, date, uses)) {
                repeats++;
            }
        }
        Double dayBudget = plan.getBudgetEur() == null ? null
                : plan.getBudgetEur().doubleValue() / plan.getDays();
        double score = evaluator.score(totals, Macros.of(plan.target()), cost, dayBudget, repeats);
        variant.applyTotals(round(totals.kcal()), round(totals.protein()), round(totals.fat()), round(totals.carbs()),
                money(totalCost), score(score));
    }

    /** Dates of recipes in confirmed plans and in the selected variants of the plan's other days. */
    private Map<UUID, Set<LocalDate>> uses(MealPlan plan, int dayNo, UUID userId) {
        Map<UUID, Set<LocalDate>> uses = confirmedUses(userId, plan.getStartDate(),
                plan.date(plan.getDays()));
        for (int other = 1; other <= plan.getDays(); other++) {
            if (other == dayNo) {
                continue;
            }
            LocalDate date = plan.date(other);
            plan.selectedVariant(other).ifPresent(v -> v.getMeals().forEach(m ->
                    uses.computeIfAbsent(m.getRecipeId(), id -> new HashSet<>()).add(date)));
        }
        return uses;
    }

    /** Recipes of the user's confirmed plans on dates within the repeat interval around the range. */
    private Map<UUID, Set<LocalDate>> confirmedUses(UUID userId, LocalDate from, LocalDate to) {
        int interval = properties.repeatIntervalDays();
        Map<UUID, Set<LocalDate>> uses = new HashMap<>();
        if (interval == 0) {
            return uses;
        }
        LocalDate windowFrom = from.minusDays(interval - 1L);
        LocalDate windowTo = to.plusDays(interval - 1L);
        // a plan of up to 7 days starting before the window can still reach into it
        for (RecipeUse use : plans.findConfirmedUses(userId, windowFrom.minusDays(6), windowTo)) {
            LocalDate date = use.date();
            if (!date.isBefore(windowFrom) && !date.isAfter(windowTo)) {
                uses.computeIfAbsent(use.recipeId(), id -> new HashSet<>()).add(date);
            }
        }
        return uses;
    }

    private boolean recentlyUsed(UUID recipeId, LocalDate date, Map<UUID, Set<LocalDate>> uses) {
        Set<LocalDate> dates = uses.get(recipeId);
        return dates != null && dates.stream()
                .anyMatch(used -> Math.abs(ChronoUnit.DAYS.between(used, date)) < properties.repeatIntervalDays());
    }

    private static NutritionTarget toTarget(TargetRequest request) {
        return new NutritionTarget(request.kcal(), request.protein(), request.fat(), request.carbs());
    }

    private static List<UUID> ids(Collection<RecipeCandidate> candidates) {
        return candidates.stream().map(RecipeCandidate::id).toList();
    }

    private static Double toDouble(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    private static BigDecimal round(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(Double value) {
        return value == null ? null : BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal score(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }
}
