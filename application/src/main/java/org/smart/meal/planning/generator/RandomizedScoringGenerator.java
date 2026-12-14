package org.smart.meal.planning.generator;

import org.smart.meal.planning.MealPlanGenerationException;
import org.smart.meal.planning.infrastructure.PlanningProperties;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Randomized generation with scoring (ADR-7, docs/domain/meal-planning.md):
 * <ol>
 *     <li>per meal: pool of recipes whose category fits the slot and whose kcal, after portion
 *     fitting, is within the slot tolerance;</li>
 *     <li>per day: K random days, a random recipe of the pool in every meal; recipes are not repeated
 *     within the day nor within the repeat interval (if the pool runs out, a repeat is allowed and
 *     penalized by the score);</li>
 *     <li>portion multipliers are tuned greedily step by step while the day score improves;</li>
 *     <li>the best days are kept, two variants sharing at most {@code maxSharedRecipes} recipes.</li>
 * </ol>
 * Recipes of all variants of a day count as used on that date, so whichever variant the user
 * selects, the repeat interval holds.
 */
@Component
public class RandomizedScoringGenerator implements MenuGenerator {

    private static final int RANDOM_TRIES = 16;
    private static final int TUNING_PASSES = 3;
    private static final double EPSILON = 1e-9;

    private final PlanningProperties properties;
    private final PortionFitter fitter;
    private final DayEvaluator evaluator;

    public RandomizedScoringGenerator(PlanningProperties properties) {
        this.properties = properties;
        this.fitter = new PortionFitter(properties.portion());
        this.evaluator = new DayEvaluator(properties.weights(), properties.tolerance());
    }

    @Override
    public List<GeneratedDay> generate(GenerationInput input) {
        List<MealPool> pools = input.meals().stream().map(meal -> pool(meal, input)).toList();

        Map<UUID, Set<LocalDate>> uses = new HashMap<>();
        input.previousUses().forEach((recipe, dates) -> uses.put(recipe, new HashSet<>(dates)));

        List<GeneratedDay> days = new ArrayList<>(input.days());
        for (int dayNo = 1; dayNo <= input.days(); dayNo++) {
            LocalDate date = input.startDate().plusDays(dayNo - 1L);
            List<Sample> samples = new ArrayList<>(properties.candidatesPerDay());
            for (int k = 0; k < properties.candidatesPerDay(); k++) {
                samples.add(sample(pools, date, uses, input));
            }
            List<Sample> best = selectDissimilar(samples);
            for (Sample variant : best) {
                for (PlannerRecipe recipe : variant.recipes) {
                    uses.computeIfAbsent(recipe.id(), id -> new HashSet<>()).add(date);
                }
            }
            days.add(new GeneratedDay(dayNo, best.stream().map(s -> s.toVariant(pools)).toList()));
        }
        return days;
    }

    private MealPool pool(MealSpec meal, GenerationInput input) {
        Macros target = meal.target(input.dailyTarget());
        List<PlannerRecipe> recipes = new ArrayList<>();
        List<Double> multipliers = new ArrayList<>();
        for (PlannerRecipe recipe : input.recipes()) {
            if (!meal.categories().contains(recipe.category())) {
                continue;
            }
            double multiplier = fitter.fit(recipe.portion().kcal(), target.kcal());
            if (evaluator.slotKcalFits(recipe.portion().kcal() * multiplier, target.kcal())) {
                recipes.add(recipe);
                multipliers.add(multiplier);
            }
        }
        if (recipes.isEmpty()) {
            throw new MealPlanGenerationException("No recipe matches the restrictions for meal " + meal.mealNo()
                    + " (" + meal.slot() + ", ~" + Math.round(target.kcal()) + " kcal)");
        }
        return new MealPool(meal, target, recipes, multipliers.stream().mapToDouble(Double::doubleValue).toArray());
    }

    private Sample sample(List<MealPool> pools, LocalDate date, Map<UUID, Set<LocalDate>> uses,
                          GenerationInput input) {
        int meals = pools.size();
        PlannerRecipe[] recipes = new PlannerRecipe[meals];
        double[] multipliers = new double[meals];
        Set<UUID> inDay = new HashSet<>();
        int repeats = 0;
        for (int i = 0; i < meals; i++) {
            MealPool pool = pools.get(i);
            int index = pick(pool, inDay, date, uses, input.random());
            if (index < 0) {
                // every recipe of the pool is used today or recently: allow a repeat, penalized by the score
                index = pickAllowingRepeat(pool, inDay, input.random());
                repeats++;
            }
            recipes[i] = pool.recipes.get(index);
            multipliers[i] = pool.multipliers[index];
            inDay.add(recipes[i].id());
        }
        return tune(new Sample(recipes, multipliers, repeats), pools, input);
    }

    /** Random recipe of the pool that is neither in the day nor used within the repeat interval; -1 if none. */
    private int pick(MealPool pool, Set<UUID> inDay, LocalDate date, Map<UUID, Set<LocalDate>> uses,
                     RandomGenerator random) {
        int size = pool.recipes.size();
        for (int attempt = 0; attempt < RANDOM_TRIES; attempt++) {
            int index = random.nextInt(size);
            if (free(pool.recipes.get(index), inDay, date, uses)) {
                return index;
            }
        }
        int offset = random.nextInt(size);
        for (int i = 0; i < size; i++) {
            int index = (offset + i) % size;
            if (free(pool.recipes.get(index), inDay, date, uses)) {
                return index;
            }
        }
        return -1;
    }

    private int pickAllowingRepeat(MealPool pool, Set<UUID> inDay, RandomGenerator random) {
        int size = pool.recipes.size();
        int offset = random.nextInt(size);
        for (int i = 0; i < size; i++) {
            int index = (offset + i) % size;
            if (!inDay.contains(pool.recipes.get(index).id())) {
                return index;
            }
        }
        return offset;
    }

    private boolean free(PlannerRecipe recipe, Set<UUID> inDay, LocalDate date, Map<UUID, Set<LocalDate>> uses) {
        return !inDay.contains(recipe.id()) && !recentlyUsed(recipe.id(), date, uses);
    }

    private boolean recentlyUsed(UUID recipeId, LocalDate date, Map<UUID, Set<LocalDate>> uses) {
        Set<LocalDate> dates = uses.get(recipeId);
        if (dates == null) {
            return false;
        }
        for (LocalDate used : dates) {
            if (Math.abs(ChronoUnit.DAYS.between(used, date)) < properties.repeatIntervalDays()) {
                return true;
            }
        }
        return false;
    }

    /** Greedy multiplier tuning: one step up or down per meal while the day score improves. */
    private Sample tune(Sample sample, List<MealPool> pools, GenerationInput input) {
        Macros totals = sample.totals();
        Double cost = sample.cost();
        double score = evaluator.score(totals, input.dailyTarget(), cost, input.dayBudget(), sample.repeats);
        for (int pass = 0; pass < TUNING_PASSES; pass++) {
            boolean improved = false;
            for (int i = 0; i < sample.recipes.length; i++) {
                PlannerRecipe recipe = sample.recipes[i];
                for (int direction : new int[]{-1, 1}) {
                    double current = sample.multipliers[i];
                    double candidate = fitter.next(current, direction);
                    if (Math.abs(candidate - current) < EPSILON
                            || !evaluator.slotKcalFits(recipe.portion().kcal() * candidate,
                            pools.get(i).target.kcal())) {
                        continue;
                    }
                    Macros newTotals = totals.plus(recipe.portion().scale(candidate - current));
                    Double newCost = cost == null ? null : cost + recipe.portionCost() * (candidate - current);
                    double newScore = evaluator.score(newTotals, input.dailyTarget(), newCost, input.dayBudget(),
                            sample.repeats);
                    if (newScore < score - EPSILON) {
                        sample.multipliers[i] = candidate;
                        totals = newTotals;
                        cost = newCost;
                        score = newScore;
                        improved = true;
                    }
                }
            }
            if (!improved) {
                break;
            }
        }
        sample.totals = totals;
        sample.cost = cost;
        sample.score = score;
        sample.withinTolerance = evaluator.withinTolerance(totals, input.dailyTarget());
        return sample;
    }

    private List<Sample> selectDissimilar(List<Sample> samples) {
        samples.sort(Comparator.comparingDouble(s -> s.score));
        List<Sample> selected = new ArrayList<>(properties.variantsPerDay());
        for (Sample sample : samples) {
            if (selected.size() == properties.variantsPerDay()) {
                break;
            }
            if (selected.stream().allMatch(other -> dissimilar(sample, other))) {
                selected.add(sample);
            }
        }
        return selected;
    }

    private boolean dissimilar(Sample a, Sample b) {
        Set<UUID> ids = a.recipeIds();
        Set<UUID> others = b.recipeIds();
        if (ids.equals(others)) {
            return false;
        }
        long shared = ids.stream().filter(others::contains).count();
        return shared <= properties.maxSharedRecipes();
    }

    private record MealPool(MealSpec meal, Macros target, List<PlannerRecipe> recipes, double[] multipliers) {
    }

    /** Mutable working state of one random day. */
    private static final class Sample {

        private final PlannerRecipe[] recipes;
        private final double[] multipliers;
        private final int repeats;
        private Macros totals;
        private Double cost;
        private double score;
        private boolean withinTolerance;

        private Sample(PlannerRecipe[] recipes, double[] multipliers, int repeats) {
            this.recipes = recipes;
            this.multipliers = multipliers;
            this.repeats = repeats;
        }

        private Macros totals() {
            Macros sum = Macros.ZERO;
            for (int i = 0; i < recipes.length; i++) {
                sum = sum.plus(recipes[i].portion().scale(multipliers[i]));
            }
            return sum;
        }

        private Double cost() {
            double sum = 0;
            for (int i = 0; i < recipes.length; i++) {
                if (recipes[i].portionCost() == null) {
                    return null;
                }
                sum += recipes[i].portionCost() * multipliers[i];
            }
            return sum;
        }

        private Set<UUID> recipeIds() {
            Set<UUID> ids = new HashSet<>();
            for (PlannerRecipe recipe : recipes) {
                ids.add(recipe.id());
            }
            return ids;
        }

        private GeneratedVariant toVariant(List<MealPool> pools) {
            List<MealChoice> meals = new ArrayList<>(recipes.length);
            for (int i = 0; i < recipes.length; i++) {
                MealSpec spec = pools.get(i).meal;
                meals.add(new MealChoice(spec.mealNo(), spec.slot(), recipes[i].id(),
                        PortionFitter.toDecimal(multipliers[i])));
            }
            return new GeneratedVariant(meals, totals, cost, score, withinTolerance);
        }
    }
}
