package org.smart.meal.catalog.importer;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Pattern;

/** Source names matter: the ingredient dictionary can map non-alcoholic cider to the same code as cider. */
final class DrinkClassifier {

    private static final Pattern ALCOHOL = Pattern.compile(
            "(?U)\\b(?:вино|шампанское|просекко|портвейн|вермут|херес|шерри|мадера|мартини|лилле|"
            + "пиво|эль|стаут|сидр|глинтвейн|ром|водка|коньяк|спирт|бренди|виски|бурбон|текила|джин|саке|"
            + "кальвадос|абсент|арак|граппа|кирш|кашаса|писко|мескаль|соджу|самогон|шнапс|ликер|биттер|"
            + "апероль|ангостура|куантро|самбука|кампари|лимончелло|настойка|бальзам|амаретто|крем де кассис|"
            + "квас|квасное сусло|хмель|кумыс|дрожжи|ржаная закваска|wine|vodka|rum|beer|whiskey|whisky|gin)\\b");
    private static final Pattern FERMENTED = Pattern.compile("(?U)\\b(?:квас|медовуха|самогон|настойка|наливка)\\b");
    private static final Pattern INSTRUCTIONS = Pattern.compile(
            "(?U)\\b(?:бродить|забродит|брожени\\w*|сбражив\\w*|водк[ауи]|рома?|текилу|вино|коньяк|виски|ликер)\\b");

    private DrinkClassifier() {}

    static boolean excluded(String title, Collection<String> ingredients, Collection<String> steps) {
        if (ingredients.isEmpty() || FERMENTED.matcher(title).find()) {
            return true;
        }
        for (String ingredient : ingredients) {
            String name = normalize(ingredient);
            if (!name.equals("имбирный эль") && !name.startsWith("безалкогольн") && ALCOHOL.matcher(name).find()) {
                return true;
            }
        }
        return steps.stream().map(DrinkClassifier::normalize).anyMatch(step -> INSTRUCTIONS.matcher(step).find());
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }
}
