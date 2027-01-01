package org.smart.meal.pricing.matching;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.Map.entry;

/**
 * English shelf names often include a brand even when the feed has no brand field.
 * Require a full name and a suitable department for brand-specific promotions.
 */
final class GroceryRules {

    private record Rule(Pattern department, Pattern name) {
        Rule(String department, String name) {
            this(Pattern.compile(department), Pattern.compile("(?:" + name + ")(?: (?:g|gr|kg|ml|l|lt|pcs))?"));
        }
    }

    private static final String CHEESE = "cheese|feta|cottage";
    private static final String MEAT = "fresh meat|fresh chicken|chicken & turkey|poultry|beef";
    private static final String VEG = "vegetable|produce|fruit market";
    private static final String SAUCE = "sauce|condiment|ketchup|mayonnaise";

    private static final Map<String, Rule> RULES = Map.ofEntries(
            entry("egg", new Rule("(^|/ *)(fresh )?eggs\\b",
                    "(?:(?:askas|michaelas|tzionis|philippos|nikiforou|frangou|vasilico|soumaki|soumakis|mintikkis|mas) )?"
                    + "(?:farm |fresh |organic |free range |medium |large |barn |corn )*eggs?(?: (?:size )?(?:m|l|xl|large|medium))?")),
            entry("flour", new Rule("flour|baking",
                    "(?:mitsides|triumph|marata|allinsons|homepride|my kouzina) (?:plain |all purpose |farina )flour"
                    + "|flour mitsides (?:plain|all purpose)|triumph flour all purpose")),
            entry("semolina", new Rule("flour|baking|grain", "(?:mitsides|triumph|bioagros) semolina")),
            entry("milk", new Rule("milk|dairy",
                    "(?:lanitis|alambra|charalambides(?: christis)?|meggle|mlekovita) (?:fresh |whole |uht |semi skimmed )*milk(?: full)?(?: fat)?")),
            entry("yogurt", new Rule("plain yog|strained yog|/ yoghurts?$|/ yogurts?$",
                    "(?:mevgal|keses|zita|kolios|best brand|alambra) (?:greek |super |strained |authentic )*yogh?urt(?: strained)?")),
            entry("butter", new Rule("butter|dairy",
                    "(?:lurpak|ardour|emborg|kerrygold|president|frico) (?:unsalted butter|butter unsalted)")),
            entry("cream", new Rule("cream|dairy",
                    "(?:arla|alambra|charalambides christis) (?:whipping|cooking) cream(?: fat)?")),
            entry("sour_cream", new Rule("cream|dairy",
                    "(?:svalea|smetana|zemaitijos|lackmann|charalambides christis) sour cream(?: fat)?")),
            entry("cottage_cheese", new Rule(CHEESE,
                    "(?:dirollo|alambra|philadelphia|president|alpiland|mlekovita|arla|olympos|adoro|dairly) cottage cheese(?: fat)?")),
            entry("cream_cheese", new Rule(CHEESE,
                    "(?:arla|dairly|alambra|philadelphia) cream cheese(?: original)?")),
            entry("feta", new Rule(CHEESE,
                    "(?:alambra|dodoni|epiros|kolios|keses|zita|charalambides christis|xorio) "
                            + "(?:greek )?fett?a(?: cheese)?(?: in brine| pdo)?|feta cheese (?:alambra|dodoni)")),
            entry("cheese_hard", new Rule(CHEESE,
                    "(?:vepo|arla|kerrygold|alambra|emborg|bonalpi|mlekovita) "
                            + "(?:vintage |sliced )?(?:edam|gouda|cheddar) (?:sliced )?cheese(?: slices| sliced)?")),
            entry("chicken_breast", new Rule(MEAT,
                    "(?:paradisiotis|nefeli|mintikkis|ayios epifanios|frangou) (?:fresh )?chicken breast(?: free range)?")),
            entry("turkey", new Rule(MEAT, "amadori turkey breast")),
            entry("beef", new Rule(MEAT,
                    "(?:(?:arlyco|kountouros|katsikidis) )?beef (?:cubes|strips|chops?|tenderloin|rump steak)")),
            entry("minced_beef", new Rule(MEAT,
                    "(?:(?:melis|cyprus|kountouros|arlyco|katsikidis|katsikides) )?(?:lean )?beef (?:meat )?minced?(?: meat)?")),
            entry("ham", new Rule("cold cuts|cured meat|sliced meat",
                    "(?:grigoriou|gregoriou|metro) (?:toast )?ham(?: slices)?|ham leg")),
            entry("potato", new Rule(VEG,
                    "(?:fresh |small |baby |bio )*potatoes(?: fresh| baby| bio| packet)?(?: cyprus)?")),
            entry("pumpkin", new Rule(VEG, "mini pumpkin")),
            entry("dill", new Rule(VEG + "|herbs", "(?:alion|gardenfresh) fresh dill")),
            entry("banana", new Rule("fruit", "bananas? (?:cyprus|ecuador|import)")),
            entry("tomato_paste", new Rule(SAUCE, "(?:mitsides|sws|kyknos) tomato paste")),
            entry("tomato_canned", new Rule(SAUCE + "|canned tomato",
                    "(?:campagna|pelargos|kyknos) (?:whole peeled|chopped|diced) tomatoes")),
            entry("mayonnaise", new Rule(SAUCE, "(?:heinz|davies|marata) mayonnaise|mayonnaise davies")),
            entry("ketchup", new Rule(SAUCE, "(?:heinz|ambrosia|df) (?:tomato )?ketchup|ketchup ambrosia")),
            entry("honey", new Rule("honey", "(?:alona|nektarina|blossom) honey(?: squeeze)?")),
            entry("almonds", new Rule("nuts", "(?:amalia|serano) (?:raw |sliced )?almonds(?: sliced| raw)?"))
    );

    private static final Pattern SPRING_ONION = Pattern.compile(
            "(?:fresh )?(?:cut )?spring onions?(?: alion| bunch)?(?: g)?", Pattern.CASE_INSENSITIVE);

    // Unknown departments are allowed at import time. Check the original name before removing the brand.
    private static final Pattern NON_FOOD_DEPARTMENT = Pattern.compile(
            "\\b(?:pets?|cat food|dog food|cat products|dog products|household|cleaning|dishwashing|laundry|"
            + "bath|haircare|hair care|personal care|skin ?care|beauty|toiletries|shaving|soap|candles?|"
            + "toys|garden|utensils|home & office|baby(?! & special diet)|babies|fragrance|perfume)\\b");
    private static final Pattern NON_FOOD_NAME = Pattern.compile(
            "\\b(?:whiskas|dreamies|pedigree|friskies|purina|dog ?food|cat ?food|kitten|puppy|"
            + "soap|shampoo|shower gel|cleaner|detergent|dishwasher|toothpaste|candles?|knife|knives)\\b");

    static boolean unsuitable(String name, String brand, String category) {
        return category != null && NON_FOOD_DEPARTMENT.matcher(category.toLowerCase(Locale.ROOT)).find()
                || NON_FOOD_NAME.matcher(name.toLowerCase(Locale.ROOT)).find()
                || brand != null && NON_FOOD_NAME.matcher(brand.toLowerCase(Locale.ROOT)).find();
    }

    private static final Pattern RAW_MEAT = Pattern.compile(
            "\\b(?:meat|chicken|poultry|beef|butcher|turkey|lamb|pork)\\b|^frozen(?: +food products)?$");
    private static final Pattern PREPARED = Pattern.compile(
            "ready|recipe|cooked|rotisserie|breaded|burger|deli|packaged cold cuts|/ *cold cuts|snack|seasoning|jerky");
    private static final Pattern POULTRY = Pattern.compile(
            "(?:(?:nefeli|petinos|paradisiotis|mintikk?is|ayios epifanios|frangou|(?:n )?sofocleous|"
            + "chicken palaichori|fytos|anna) )?(?:(?:fresh|free range|boneless) )*"
            + "(whole chicken|chicken (?:wings?|drumsticks?|thighs?|breasts?|livers?|hearts?|gizzards?|"
            + "legs?|leg quarter|(?:inner )?fillet(?: inner)?|(?:leg )?minced?(?: meat)?))"
            + "(?: bone in| boneless| skinless| no skin| without skin bones| skinless boneless| boneless skinless)?"
            + "(?: kg| gr| g)?");
    private static final Pattern BEEF = Pattern.compile(
            "(?:(?:arlyco|kountouros|katsikid[ie]s|melis|french|australian|boneless dutch) )?"
            + "(?:stewing beef|beef (?:knuckle|topside|fillet|shank|shin|shoulder|flank|sirloin|ribeye|"
            + "striploin|tenderloin|cubes|chops?|strips|rump)(?: steak)?(?: local produce| in| denmark| uruguay)?)"
            + "(?: kg| gr| g)?");
    private static final Pattern LIVER = Pattern.compile("(?:fresh )?(?:beef|veal|calf|ox) liver(?: kg| gr| g)?");
    private static final Pattern CANDY = Pattern.compile("m m(?: s)? (?:chocolate|salted caramel)");
    // Unlike a pack size, the fat content selects a distinct ingredient in the recipe dictionary.
    private static final Pattern DRINKING_CREAM_10 = Pattern.compile(
            "(?:drinking cream for coffee \"svalya\" sterilized 10\\s*% \\d+\\s*ml"
                    + "|ultra-pasteurized drinking cream\\s*10\\s*% \"galichina\" \\d+\\s*g)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CREAM = Pattern.compile(
            "(?:(?:meggle )?(?:milk |dairy )?|alambra (?:milk|cooking|whipping) )cream (10|20|22|23)\\s*%(?: fat)?(?:,? \\d+\\s*(?:l|ml|g))?", Pattern.CASE_INSENSITIVE);

    static String dictionaryText(String text, String category, String original) {
        // The English dictionary has "green onions" but "spring onions" would match plain onion.
        if (SPRING_ONION.matcher(text).matches()) {
            return "green onions";
        }
        String lower = text.toLowerCase(Locale.ROOT);
        String shelf = category == null ? "" : category.toLowerCase(Locale.ROOT);
        if ((shelf.contains("dairy") || shelf.contains("milk cream")) && !shelf.contains("sour cream")
                && !shelf.contains("ice cream")) {
            if (DRINKING_CREAM_10.matcher(original.strip()).matches()) {
                return "cream 10%";
            }
            Matcher cream = CREAM.matcher(original.strip());
            if (cream.matches()) {
                return "cream " + cream.group(1) + "%";
            }
        }
        if (CANDY.matcher(lower).matches() && shelf.contains("chocolat")) {
            return "candy";
        }
        if (!RAW_MEAT.matcher(shelf).find() || PREPARED.matcher(shelf).find()) {
            return text;
        }
        Matcher poultry = POULTRY.matcher(lower);
        if (poultry.matches()) {
            String cut = poultry.group(1);
            if (cut.contains("mince")) {
                return "minced chicken";
            }
            if (cut.contains("fillet")) {
                return "chicken breast";
            }
            return cut.equals("chicken leg quarter") ? "chicken leg" : cut;
        }
        if (BEEF.matcher(lower).matches()) {
            return "beef";
        }
        return LIVER.matcher(lower).matches() ? "beef liver" : text;
    }

    private GroceryRules() {
    }

    // Neither a bare "chickpeas" nor a brand-stripped "tahini" tells us the preparation.
    static boolean requiresReview(String code) {
        return switch (code) {
            case "chickpeas", "chickpeas_dry", "chickpeas_canned", "chickpeas_cooked", "chickpea_sprouts",
                    "chickpea_puree", "brown_chickpeas", "chickpea_flour", "tahini", "pita" -> true;
            default -> false;
        };
    }

    static boolean compatible(String code, String text, String category) {
        if (code.startsWith("wine_") || code.equals("herring_wine_sauce")) return false;
        String department = category == null ? "" : category.strip().toLowerCase(Locale.ROOT);
        String label = text.toLowerCase(Locale.ROOT);
        // A brand stripped from a chocolate bar or a deli cut can leave just "milk" or "chicken breast".
        boolean incompatible = switch (code) {
            case "milk" -> department.contains("chocolate");
            // Some Wolt stores decorate the alcohol department with emoji, bypassing the import filter.
            case "rum", "whisky", "liqueur", "cream_liqueur", "amaretto", "brandy", "tequila", "gin",
                    "vodka", "wine", "fortified_wine", "beer", "cider", "sake", "mirin" -> true;
            case "chocolate" -> department.contains("ice cream") || label.contains("cocoa powder");
            case "baking_powder" -> label.contains("cocoa powder");
            case "cream" -> department.contains("ice cream");
            case "dried_herbs" -> label.startsWith("fresh ");
            case "sesame" -> label.contains("tahini");
            case "chickpeas_dry" -> department.contains("frozen") || department.contains("canned")
                    || department.contains("tinned") || department.contains("ready");
            case "tahini" -> department.contains("chilled dips");
            case "walnuts" -> label.contains("cashew");
            case "bulgur" -> label.contains("couscous");
            case "chicken", "chicken_breast", "chicken_drumstick", "chicken_thigh", "chicken_leg",
                    "chicken_wing", "chicken_liver", "chicken_gizzards", "chicken_hearts", "minced_chicken",
                    "turkey", "beef", "minced_beef", "beef_liver", "veal_tenderloin", "minced_pork", "pork", "lamb" ->
                    !RAW_MEAT.matcher(department).find() || PREPARED.matcher(department).find()
                            || department.startsWith("cold cuts");
            case "green_onion" -> label.startsWith("leek") || label.contains(" leek");
            case "peach", "orange", "lemon" -> department.startsWith("drinks");
            case "vanilla" -> department.contains("ice cream") || department.contains("candle");
            default -> false;
        };
        return !incompatible;
    }

    static double confidence(String code, String text, String category, double coverage) {
        Rule rule = RULES.get(code);
        return category != null && rule != null && rule.department().matcher(category.strip().toLowerCase(Locale.ROOT)).find()
                && rule.name().matcher(text.toLowerCase(Locale.ROOT)).matches() ? 1 : coverage;
    }
}
