package org.smart.meal.pricing.scraper;

import org.smart.meal.pricing.domain.WineSelection;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Shared by the source adapters, the snapshot boundary and matching of previously stored products. */
@ConfigurationProperties("smartmeal.pricing.product-filter")
public record ProductImportFilter(List<String> excluded, List<String> metro, List<String> wolt,
                                  List<String> collections, List<String> knownDepartments) {

    private static final Pattern OTHER_WINES = Pattern.compile(
            "(?:^|/)(?:ros[eé] wines?|champagnes?|(?:prosecco,|champagne & )?sparkling wines?)(?: ?🍾)?$");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern SEPARATORS = Pattern.compile(" *([/,]) *");

    // METRO lists non-alcoholic alternatives and mixers alongside alcoholic drinks.
    private static final Pattern ALCOHOL_FREE = Pattern.compile(
            "(^|[^a-z0-9.,])(non[ -]?alcoholic|alcohol[ -]?free|zero alcohol|0([.,]0+)? *%)([^a-z0-9]|$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MIXER = Pattern.compile(
            "^(schweppes pink grapefruit|tonic water|soda water|ginger ale)\\b", Pattern.CASE_INSENSITIVE);

    public ProductImportFilter {
        excluded = rules(excluded);
        metro = rules(metro);
        wolt = rules(wolt);
        collections = rules(collections);
        knownDepartments = rules(knownDepartments);
    }

    private static List<String> rules(List<String> paths) {
        return paths == null ? List.of() : paths.stream().map(ProductImportFilter::normalize)
                .filter(p -> !p.isEmpty()).distinct().toList();
    }

    private static String normalize(String path) {
        if (path == null) {
            return "";
        }
        String compact = SPACES.matcher(path.strip().toLowerCase(Locale.ROOT)).replaceAll(" ");
        return SEPARATORS.matcher(compact).replaceAll("$1");
    }

    private static boolean matches(List<String> rules, String path) {
        for (String rule : rules) {
            if (path.startsWith(rule) && (path.length() == rule.length() || path.charAt(rule.length()) == '/')) {
                return true;
            }
        }
        return false;
    }

    public static boolean alcoholFree(String name) {
        return name != null && ALCOHOL_FREE.matcher(name).find();
    }

    /** Only skip a whole branch if it can be rejected without seeing individual cards. */
    public boolean excluded(String storeCode, String category) {
        return excluded(storeCode, category, null);
    }

    public boolean excluded(String storeCode, String category, String name) {
        String path = normalize(category);
        String code = storeCode.toUpperCase(Locale.ROOT);
        boolean excludedPath = matches(excluded, path)
                || OTHER_WINES.matcher(path).find()
                || ("METRO".equals(code) && matches(metro, path))
                || ((code.startsWith("WOLT_") || code.startsWith("SKLAVENITIS_WOLT_")) && matches(wolt, path));
        // Only reopen specific wine leaves under the excluded drinks departments.
        if (excludedPath && WineSelection.colourShelf(category)
                && (path.startsWith("drinks/wines & champagnes/") || path.startsWith("alcohol/")
                    || path.startsWith("alcoholic beverages/") || path.startsWith("drinks/alcoholic beverages/"))) {
            excludedPath = false;
        }
        if (name == null) {
            return excludedPath;
        }
        if (!excludedPath) {
            return NonFoodNames.matches(path, SPACES.matcher(name).replaceAll(" "));
        }
        if ("METRO".equals(code)) {
            if (path.equals("drinks/wine") && WineSelection.code(category, name) != null) {
                return false;
            }
            if (path.equals("drinks/spirits & mixers") && MIXER.matcher(name.strip()).find()) {
                return false;
            }
            if (path.equals("drinks/beer & cider") || path.equals("drinks/wine") || path.equals("drinks/spirits & mixers")) {
                return !ALCOHOL_FREE.matcher(name).find();
            }
        }
        return true;
    }

    // Only the collection itself is ambiguous. A specific child such as Drinks / Juices is usable.
    boolean collection(String category) {
        return collections.contains(normalize(category));
    }

    public boolean known(String category) {
        String path = normalize(category);
        return matches(knownDepartments, path) || matches(collections, path);
    }
}
