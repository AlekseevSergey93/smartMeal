package org.smart.meal.catalog.importer;

import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.Difficulty;
import org.smart.meal.catalog.Equipment;
import org.smart.meal.catalog.MealCategory;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Maps source values to reference codes: recipeCuisine -> {@link Cuisine}, recipeCategory ->
 * {@link MealCategory}, step texts -> {@link Equipment}, and estimates {@link Difficulty}.
 * Keyword tables cover RU (eda.ru) and generic EN values; order matters, the first match wins.
 */
public final class RecipeClassifier {

    private static final Map<Cuisine, List<String>> CUISINE_KEYWORDS = new LinkedHashMap<>();
    private static final Map<MealCategory, List<String>> CATEGORY_KEYWORDS = new LinkedHashMap<>();
    private static final Map<Equipment, Pattern> EQUIPMENT_PATTERNS = new LinkedHashMap<>();

    /** Source categories that are not meals as a whole, but may contain dishes (pickles, vegetable caviar). */
    private static final List<String> PRESERVE_OR_SAUCE_CATEGORIES = List.of("заготовк", "соус", "маринад",
            "preserve", "canning", "sauce", "condiment", "marinade");
    /** Title words of a preserve or sauce that is eaten as an addition, not as a dish: never a meal category. */
    private static final Pattern NOT_A_DISH = pattern("варень", "джем", "повидл", "конфитюр", "мармелад", "компот",
            "сироп", "соус", "^маринад", "маринад для", "заправк", "дрессинг", "кетчуп", "аджик", "ткемали", "чатни",
            "песто", "сальса", "велюте", "васаби", "майонез", "уксус", "паста", "тесто", "приправ", "настойк", "смес",
            "jam", "jelly", "syrup", "sauce", "dressing", "marinade", "ketchup", "relish", "chutney", "pesto", "dough");
    private static final Pattern SALAD_TITLE = pattern("салат", "salad");
    private static final Pattern SNACK_TITLE = pattern("икра", "маринованн", "солен", "квашен", "огурц",
            "помидор", "томат", "капуст", "лечо", "гриб", "грузд", "баклажан", "кабачк", "перец", "перц", "свекл",
            "морков", "чеснок", "овощ", "сыр", "закуск", "хумус", "паштет", "сало", "pickle", "cheese", "spread");

    // Restrict title overrides to the head noun. "Шашлык в соевом соусе" remains a meal.
    private static final String ADJECTIVES = "^(?:[а-я-]+(?:ый|ой|ий|ая|яя|ое|ее) ){0,3}";
    private static final Pattern MARINADE = pattern(ADJECTIVES + "(?:соус-)?маринад\\b",
            "^шашлык на коньяке$", "^мясо в лимонном маринаде$",
            "^свиной шашлык, маринованный", "^маринованная свинина в гранатовом соке$");
    private static final Pattern CONDIMENT = pattern(ADJECTIVES
            + "(?:соус|заправка|майонез|кетчуп|песто|аджика|ткемали|чатни|сальса|дип|хреновина)\\b");
    private static final Pattern BEVERAGE = pattern(ADJECTIVES + "(?:компот|сок)\\b");
    private static final Pattern DRINK_BASE = pattern(ADJECTIVES + "(?:сироп|смесь для горячего шоколада)\\b",
            "^калиновое варенье$", "^крем фреш$", "^лед со свежей мятой$", "^клюквенный лед с черникой$",
            "^ледяные кубики", "^фруктовый лед$", "^кордиал$", "^замороженный чай с ");
    private static final Pattern SAUCE_SECTION_SNACK = pattern("^(?:домашний |творожный )*сыр\\b",
            "^плавленный сыр ", "^кабачковая икра ", "^паштет из ", "^грибной паштет ", "^хумус ");
    private static final Pattern NON_MEAL_PRESERVE = pattern("^соленая карамель", "^соль ", "^зелень ",
            "сушеная$", "мороженая тыква", "^целые листья ", "для салата", "^маринованный лук для");
    private static final Pattern PREPARATION = pattern("маринован", "малосольн", "^солен", "квашен", "мочен",
            "^крем-сыр", "^томатное пюре", "^томат-пюре", "^помидоры с чесноком",
            "^нутовая мука$", "^топленое масло", "^пареная брусника", "^замороженное томатное пюре",
            "^грибы на зиму", "^маринование ", "^свекла на зиму", "^томатная паста");

    static {
        CUISINE_KEYWORDS.put(Cuisine.RUSSIAN, List.of("русск", "советск", "украинск", "белорусск", "russian", "ukrainian"));
        CUISINE_KEYWORDS.put(Cuisine.GREEK, List.of("греческ", "кипрск", "greek", "cypriot"));
        CUISINE_KEYWORDS.put(Cuisine.ITALIAN, List.of("итальянск", "italian"));
        CUISINE_KEYWORDS.put(Cuisine.FRENCH, List.of("французск", "french"));
        CUISINE_KEYWORDS.put(Cuisine.JAPANESE, List.of("японск", "japanese"));
        CUISINE_KEYWORDS.put(Cuisine.ASIAN, List.of("азиатск", "китайск", "тайск", "корейск", "вьетнамск", "индийск",
                "паназиатск", "asian", "chinese", "thai", "korean", "vietnamese", "indian", "filipino", "indonesian"));
        CUISINE_KEYWORDS.put(Cuisine.MEXICAN, List.of("мексиканск", "mexican", "tex-mex"));
        CUISINE_KEYWORDS.put(Cuisine.AMERICAN, List.of("американск", "american", "southern", "cajun", "creole"));
        CUISINE_KEYWORDS.put(Cuisine.MEDITERRANEAN, List.of("средиземноморск", "испанск", "турецк", "ливанск",
                "марокканск", "ближневосточн", "mediterranean", "spanish", "turkish", "lebanese", "moroccan", "middle eastern"));

        CATEGORY_KEYWORDS.put(MealCategory.BREAKFAST, List.of("завтрак", "каша", "breakfast", "brunch"));
        CATEGORY_KEYWORDS.put(MealCategory.SOUP, List.of("суп", "бульон", "soup", "stew", "chili", "chowder"));
        CATEGORY_KEYWORDS.put(MealCategory.SALAD, List.of("салат", "salad"));
        CATEGORY_KEYWORDS.put(MealCategory.DESSERT, List.of("десерт", "выпечк", "торт", "пирожн", "dessert", "cake",
                "cookie", "pie", "sweet"));
        CATEGORY_KEYWORDS.put(MealCategory.SNACK, List.of("закуск", "сэндвич", "бутерброд", "appetizer", "snack", "sandwich"));
        CATEGORY_KEYWORDS.put(MealCategory.MAIN, List.of("основн", "горяч", "паста", "пицц", "ризотто", "плов",
                "main", "dinner", "lunch", "entree", "pasta", "pizza"));

        EQUIPMENT_PATTERNS.put(Equipment.MULTICOOKER, pattern("мультиварк", "slow cooker", "instant pot", "pressure cooker", "multicooker"));
        EQUIPMENT_PATTERNS.put(Equipment.OVEN, pattern("духовк", "запек", "выпек", "oven", "bake", "baking", "roast", "broil"));
        EQUIPMENT_PATTERNS.put(Equipment.PAN, pattern("сковород", "сотейник", "skillet", "frying pan", "\\bwok\\b", "saute pan"));
        EQUIPMENT_PATTERNS.put(Equipment.POT, pattern("кастрюл", "сотейник", "казан", "\\bpot\\b", "saucepan", "dutch oven", "stockpot"));
        EQUIPMENT_PATTERNS.put(Equipment.GRILL, pattern("гриль", "мангал", "\\bgrill"));
        EQUIPMENT_PATTERNS.put(Equipment.BLENDER, pattern("блендер", "комбайн", "blender", "food processor"));
        EQUIPMENT_PATTERNS.put(Equipment.KNIFE, pattern("нарез", "наруб", "нашинк", "\\bнож", "\\bknife", "\\bchop", "\\bslice", "\\bdice", "\\bmince"));
    }

    private RecipeClassifier() {
    }

    /** {@link Cuisine#OTHER} when the source gives no cuisine or an unknown one. */
    public static Cuisine cuisine(Collection<String> sourceValues) {
        String text = joined(sourceValues);
        for (Map.Entry<Cuisine, List<String>> entry : CUISINE_KEYWORDS.entrySet()) {
            if (entry.getValue().stream().anyMatch(text::contains)) {
                return entry.getKey();
            }
        }
        return Cuisine.OTHER;
    }

    public static MealCategory mealCategory(Collection<String> sourceValues, String title) {
        return mealCategory(sourceValues, title, List.of(), List.of());
    }

    /** Catalog-only categories never fill a meal slot, even if the source calls a sauce a snack. */
    public static MealCategory mealCategory(Collection<String> sourceValues, String title,
                                            Collection<String> ingredients, Collection<String> steps) {
        String text = joined(sourceValues);
        String name = title == null ? "" : title.toLowerCase(Locale.ROOT).replace('ё', 'е');
        boolean drinks = text.equals("напитки");
        boolean sauces = text.equals("соусы и маринады");
        boolean preserves = text.equals("заготовки");
        boolean specialSection = drinks || sauces || preserves;
        if (specialSection && DRINK_BASE.matcher(name).find()) {
            return MealCategory.PRESERVE;
        }
        boolean beverage = drinks || (specialSection && BEVERAGE.matcher(name).find());
        if (specialSection && name.startsWith("вино из ")) {
            return null;
        }
        if (beverage && DrinkClassifier.excluded(name, ingredients, steps)) {
            return null;
        }
        if (sourceValues != null && sourceValues.size() == 1) {
            MealCategory meal = ReviewedMeals.find(sourceValues.iterator().next(), title, ingredients);
            if (meal != null) {
                return meal;
            }
        }
        if (beverage) {
            return MealCategory.DRINK;
        }
        if (MARINADE.matcher(name).find()) {
            return MealCategory.MARINADE;
        }
        if (CONDIMENT.matcher(name).find()) {
            return MealCategory.SAUCE;
        }
        if (sauces || preserves) {
            if (name.endsWith("горчица") || name.endsWith("аджики") || name.startsWith("луковая приправа")) {
                return MealCategory.SAUCE;
            }
            if (sauces) {
                if (name.startsWith("салат ")) {
                    return MealCategory.SALAD;
                }
                if (SAUCE_SECTION_SNACK.matcher(name).find()) {
                    return MealCategory.SNACK;
                }
                return PREPARATION.matcher(name).find() ? MealCategory.PRESERVE : MealCategory.SAUCE;
            }
            MealCategory dish = dishByTitle(name);
            return dish == null || NON_MEAL_PRESERVE.matcher(name).find() ? MealCategory.PRESERVE : dish;
        }
        for (Map.Entry<MealCategory, List<String>> entry : CATEGORY_KEYWORDS.entrySet()) {
            if (entry.getValue().stream().anyMatch(text::contains)) {
                return entry.getKey();
            }
        }
        if (PRESERVE_OR_SAUCE_CATEGORIES.stream().anyMatch(text::contains)) {
            return dishByTitle(name);
        }
        return null;
    }

    private static MealCategory dishByTitle(String title) {
        if (NOT_A_DISH.matcher(title).find()) {
            return null;
        }
        if (SALAD_TITLE.matcher(title).find()) {
            return MealCategory.SALAD;
        }
        return SNACK_TITLE.matcher(title).find() ? MealCategory.SNACK : null;
    }

    public static Set<Equipment> equipment(Collection<String> stepTexts) {
        String text = joined(stepTexts);
        Set<Equipment> result = EnumSet.noneOf(Equipment.class);
        EQUIPMENT_PATTERNS.forEach((equipment, pattern) -> {
            if (pattern.matcher(text).find()) {
                result.add(equipment);
            }
        });
        return result;
    }

    /** Heuristic: sources rarely provide difficulty, so it is estimated from time and number of steps. */
    public static Difficulty difficulty(Integer cookTimeMin, int steps, int ingredients) {
        int time = cookTimeMin == null ? 0 : cookTimeMin;
        if (time > 120 || steps > 12 || ingredients > 15) {
            return Difficulty.HARD;
        }
        if ((cookTimeMin != null && time <= 30) && steps <= 6 && ingredients <= 8) {
            return Difficulty.EASY;
        }
        return Difficulty.MEDIUM;
    }

    private static Pattern pattern(String... alternatives) {
        return Pattern.compile(String.join("|", alternatives), Pattern.UNICODE_CHARACTER_CLASS | Pattern.CASE_INSENSITIVE);
    }

    private static String joined(Collection<String> values) {
        return values == null ? "" : String.join(" | ", values).toLowerCase(Locale.ROOT).replace('ё', 'е');
    }
}
