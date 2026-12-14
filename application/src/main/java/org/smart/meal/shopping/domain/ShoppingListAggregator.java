package org.smart.meal.shopping.domain;

import org.smart.meal.catalog.PortionIngredientLine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Sums the ingredient lines of the planned meals:
 * {@code total(ingredient) = Σ grams_per_portion × portions}, where the portions of a recipe are the sum of
 * the portion multipliers of all its meals in the plan.
 * <p>
 * Lines of one canonical ingredient are merged; lines not matched with a canonical ingredient are merged
 * by the normalized name, so they stay in the list. A line without a known weight (can, package, to taste)
 * marks the item {@code amountIncomplete}; when no line of the item has a weight, the total is {@code null}.
 * Pure code: no Spring, no database.
 */
public final class ShoppingListAggregator {

    private ShoppingListAggregator() {
    }

    /**
     * @param portionsByRecipe portions of each planned recipe over the whole plan, in menu order
     * @param lines            ingredient lines of these recipes for one portion, in recipe order
     * @return items in the order their first line appears in the menu (the name of an unmatched item is
     *         the name of its first line)
     */
    public static List<AggregatedItem> aggregate(Map<UUID, BigDecimal> portionsByRecipe,
                                                 List<PortionIngredientLine> lines) {
        Map<UUID, List<PortionIngredientLine>> linesByRecipe = lines.stream()
                .collect(Collectors.groupingBy(PortionIngredientLine::recipeId, Collectors.toList()));
        Map<String, Accumulator> byKey = new LinkedHashMap<>();
        portionsByRecipe.forEach((recipeId, portions) -> {
            for (PortionIngredientLine line : linesByRecipe.getOrDefault(recipeId, List.of())) {
                byKey.computeIfAbsent(key(line), k -> new Accumulator(line))
                        .add(line.gramsPerPortion() == null ? null : line.gramsPerPortion().multiply(portions));
            }
        });
        List<AggregatedItem> items = new ArrayList<>(byKey.size());
        byKey.values().forEach(acc -> items.add(acc.toItem()));
        return items;
    }

    private static String key(PortionIngredientLine line) {
        return line.ingredientId() != null
                ? "id:" + line.ingredientId()
                : "name:" + normalize(line.name());
    }

    static String normalize(String name) {
        return name.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** Total amount of one ingredient (or of one unmatched name) over the plan. */
    public record AggregatedItem(UUID ingredientId, String name, BigDecimal totalGrams, boolean amountIncomplete,
                                 boolean staple) {
    }

    private static final class Accumulator {

        private final UUID ingredientId;
        private final String name;
        private final boolean staple;
        private BigDecimal grams;
        private boolean incomplete;

        private Accumulator(PortionIngredientLine first) {
            this.ingredientId = first.ingredientId();
            this.name = first.name().strip();
            this.staple = first.staple();
        }

        private void add(BigDecimal lineGrams) {
            if (lineGrams == null) {
                incomplete = true;
            } else {
                grams = grams == null ? lineGrams : grams.add(lineGrams);
            }
        }

        private AggregatedItem toItem() {
            BigDecimal total = grams == null ? null : grams.setScale(2, RoundingMode.HALF_UP);
            return new AggregatedItem(ingredientId, name, total, incomplete, staple);
        }
    }
}
