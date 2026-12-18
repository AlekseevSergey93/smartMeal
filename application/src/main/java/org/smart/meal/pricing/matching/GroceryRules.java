package org.smart.meal.pricing.matching;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static java.util.Map.entry;

/**
 * English shelf names often include a brand even when the feed has no brand field.
 * Only promote an existing dictionary suggestion when both the department and the
 * entire cleaned name fit the ingredient. Do not remove arbitrary leading words.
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
            "(?:fresh )?(?:cut )?spring onions?(?: alion)?(?: g)?", Pattern.CASE_INSENSITIVE);

    static String dictionaryText(String text) {
        // The English dictionary has "green onions" but "spring onions" would match plain onion.
        return SPRING_ONION.matcher(text).matches() ? "green onions" : text;
    }

    private GroceryRules() {
    }

    static double confidence(String code, String text, String category, double coverage) {
        if (category == null) {
            return coverage;
        }
        String department = category.strip().toLowerCase(Locale.ROOT);
        // A brand stripped from a chocolate bar or a deli cut can leave just "milk" or "chicken breast".
        boolean incompatible = switch (code) {
            case "milk" -> department.contains("chocolate");
            case "chicken_breast", "turkey" -> department.contains("cold cuts");
            case "green_onion" -> text.toLowerCase(Locale.ROOT).startsWith("leek");
            case "peach", "orange", "lemon" -> department.startsWith("drinks");
            case "vanilla" -> department.contains("ice cream") || department.contains("candle");
            default -> false;
        };
        if (incompatible) {
            return 0;
        }
        Rule rule = RULES.get(code);
        return rule != null && rule.department().matcher(department).find()
                && rule.name().matcher(text.toLowerCase(Locale.ROOT)).matches() ? 1 : coverage;
    }
}
