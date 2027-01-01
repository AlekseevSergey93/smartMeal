package org.smart.meal.pricing.domain;

import org.smart.meal.identity.WineTier;
import org.smart.meal.pricing.scraper.ProductImportFilter;
import org.smart.meal.pricing.scraper.ScrapedProduct;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Only still, dry red and white wine. A shelf is not by itself evidence that a wine is dry. */
public final class WineSelection {
    private static final int LIMIT = 5;
    private static final BigDecimal STANDARD_ML = BigDecimal.valueOf(750);
    private static final Pattern LEAF = Pattern.compile("(?i)(?:^|/)\\s*(red|white) wines?\\s*$");
    private static final Pattern MIXED = Pattern.compile(
            "(?i)^(?:.*/\\s*(?:(?:local|imported|old world|new world|greek|italian|premium|small|(?:🍷*\\s*)?bio) )?wines?"
            + "|.*/\\s*(?:wines & aperitifs|wine for cooking|wine,\\s*cider)"
            + "|.*\\bwine\\b[^/]*/\\s*(?:miniature bottles|offers))\\s*$");
    private static final Pattern RED = Pattern.compile("\\bred\\b");
    private static final Pattern WHITE = Pattern.compile("\\bwhite\\b");
    private static final Pattern DRY = Pattern.compile("\\bdry\\b");
    private static final Pattern EXCLUDE = Pattern.compile(
            "semi|mediu[mn]|sweet|off[ -]?dry|sparkling|champagne|brut|prosecco|ros[eé]|dessert|sherry|vermouth|"
            + "fortified|\\b(?:port|cider|beer|gin|vodka|rum|whisk[e]?y|liqueur|tequila|brandy|aperitif)\\b|sangria|vinegar|sauce|cooking|non[ -]?alc|alcohol[ -]?free|dealcohol|"
            + "zero alcohol|(?<![\\d.,])0(?:[.,]0+)?\\s*%|\\d\\s*[x×]\\s*\\d|\\bx\\s*\\d+\\b");

    private WineSelection() {}

    public static boolean shelf(String category) {
        return category != null && (LEAF.matcher(category).find() || MIXED.matcher(category).matches());
    }

    /** Explicitly allow subcategories for individual colours, never the entire alcohol department. */
    public static boolean colourShelf(String category) {
        return category != null && LEAF.matcher(category).find();
    }

    public static String code(String category, String label) {
        if (!shelf(category) || label == null || ProductImportFilter.alcoholFree(label)) return null;
        String name = label.toLowerCase(Locale.ROOT);
        if (!DRY.matcher(name).find() || EXCLUDE.matcher(name).find()) return null;
        var leaf = LEAF.matcher(category);
        String colour = leaf.find() ? leaf.group(1).toLowerCase(Locale.ROOT) : "";
        boolean red = colour.equals("red") || RED.matcher(name).find();
        boolean white = colour.equals("white") || WHITE.matcher(name).find();
        if (red == white) return null;
        return red ? "wine_red_dry" : "wine_white_dry";
    }

    public static boolean dry(String code) {
        return "wine_red_dry".equals(code) || "wine_white_dry".equals(code);
    }

    public static BigDecimal perBottle(BigDecimal price, BigDecimal ml) {
        return price.multiply(STANDARD_ML).divide(ml, 2, RoundingMode.HALF_UP);
    }

    public static WineTier tier(BigDecimal price, Pack pack) {
        if (pack == null || pack.unit() != PackUnit.ML) return null;
        BigDecimal scaled = price.multiply(STANDARD_ML);
        if (scaled.compareTo(pack.qty().multiply(BigDecimal.valueOf(3))) < 0
                || scaled.compareTo(pack.qty().multiply(BigDecimal.valueOf(12))) > 0) {
            return null;
        }
        if (scaled.compareTo(pack.qty().multiply(BigDecimal.valueOf(5))) < 0) return WineTier.ECONOMY;
        return scaled.compareTo(pack.qty().multiply(BigDecimal.valueOf(8))) <= 0 ? WineTier.STANDARD : WineTier.PREMIUM;
    }

    private record Bottle(ScrapedProduct product, WineTier tier, BigDecimal price, BigDecimal volume) {}

    /** One store per call. Sample each price range before taking a second label from the same range. */
    public static List<ScrapedProduct> select(Collection<ScrapedProduct> products, LocalDate today) {
        List<ScrapedProduct> kept = new ArrayList<>();
        Map<String, List<Bottle>> groups = new LinkedHashMap<>();
        for (ScrapedProduct product : products) {
            if (!shelf(product.category()) || ProductImportFilter.alcoholFree(product.name())) {
                kept.add(product);
                continue;
            }
            String code = code(product.category(), product.name());
            if (code == null || !product.available()) continue;
            Pack pack = PackParser.forPricing(product.pack(), product.name());
            BigDecimal price = EffectivePrice.of(product.regularPrice(), product.promoPrice(), product.promoUntil(), today);
            WineTier tier = tier(price, pack);
            if (tier == null) continue;
            groups.computeIfAbsent(code, ignored -> new ArrayList<>())
                    .add(new Bottle(product, tier, perBottle(price, pack.qty()), pack.qty()));
        }
        for (List<Bottle> bottles : groups.values()) {
            bottles.sort(Comparator.comparing(Bottle::price).thenComparing(b -> b.product().externalId()));
            Set<String> labels = new HashSet<>();
            bottles.removeIf(b -> !labels.add(b.product().name().strip().toLowerCase(Locale.ROOT)));
            List<Bottle> selected = new ArrayList<>();
            for (int pass = 0; pass < 2; pass++) {
                for (WineTier tier : List.of(WineTier.STANDARD, WineTier.ECONOMY, WineTier.PREMIUM)) {
                    if (selected.size() == LIMIT) break;
                    bottles.stream().filter(b -> b.tier() == tier && !selected.contains(b))
                            .min(Comparator.comparing(b -> selected.stream().anyMatch(prev ->
                                    prev.tier() == tier && prev.volume().equals(b.volume()))))
                            .ifPresent(selected::add);
                }
            }
            // If all bottles fall into one range, still offer a third option where possible.
            if (selected.size() < 3) {
                bottles.stream().filter(b -> !selected.contains(b)).findFirst().ifPresent(selected::add);
            }
            selected.stream().map(Bottle::product).forEach(kept::add);
        }
        return kept;
    }
}
