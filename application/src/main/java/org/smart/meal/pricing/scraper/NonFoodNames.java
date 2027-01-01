package org.smart.meal.pricing.scraper;

import java.util.regex.Pattern;

/** Original shelf names in mixed departments. Paths use ProductImportFilter's normalized form. */
final class NonFoodNames {

    private NonFoodNames() {}

    // Medicines also appear in ordinary sweets sections. "Lozenges" alone can just mean candy.
    private static final Pattern MEDICINE = words(
            "aspirin|aspro clear|rennie|strepsils|panadol|paracetamol|nurofen|ibuprofen|gaviscon|voltaren"
            + "|maalox|imodium|coldrex|solpadeine|acetaminophen|nasal inhaler|vapour rub");
    private static final Pattern TOBACCO = words(
            "cigarettes?|e-cigarettes?|heated tobacco|rolling tobacco|nicotine pouches?|disposable vapes?"
            + "|marlboro|terea|iqos|veev|lost mary|elf ?bar");
    private static final Pattern ELECTRONICS = words(
            "batteries|alkaline battery|duracell|power ?banks?|earphones?|earbuds|headphones|phone chargers?"
            + "|usb[- ]?c|bluetooth speakers?");
    private static final Pattern KITCHEN = words(
            "chopsticks|kitchen knife|peeler|saucepan|corkscrew|colander|baking tray|spatula|cutting board"
            + "|paper plates|plastic cups|paper cups");
    private static final Pattern FRYING_PAN = words("frying pans?");
    private static final Pattern CLOTHING = words("tights|socks|underwear|swim ?wear|sweatshirts?|leggings|slippers?");
    private static final Pattern SHOES = words("shoes|sandals|flip[- ]?flops");
    private static final Pattern GARDEN = words(
            "potted plants?|orchid plant|hanging plant|fruit tree|indoor plant|outdoor plant|plant \\d+ ?cm"
            + "|garden soil|potting soil|planting soil|flower pots?|watering can|garden hose|plant trellis|flower soil");

    // Vitamin water, protein bars, cocoa and sauces can share shelves with supplements.
    private static final Pattern SUPPLEMENT = words(
            "(?:\\d+ ?)?(?:tabs?|tabl|tablets?|caps|capsules?|softgels?)|gummies|creatine monohydrate"
            + "|dietary supplements?|probiotic no|supravit|jelovit|moleqlar omegasol|vitamin d3 k2 drops"
            + "|sapiens polyvita");
    private static final Pattern TOY = words(
            "toys?|funko|lego|hasbro|hot wheels|bratz|barbie|miniverse|blind box|board game|jigsaw puzzle"
            + "|dolls?|plush|squish(?:y|ies)|slime|figures?|collectible|clay|taba mochi|mr ?beast lab"
            + "|carrera|diorama|trading cards?|tcg|sticker (?:book|sheet)|replica hat|mug|jug|ramen bowl"
            + "|collector capsule|rubber duck|rc vehicle|just play|jada|desk lamp|shopper bag|shopping bag"
            + "|pens|stress[- ]relief|body scents");

    static boolean matches(String path, String name) {
        if (MEDICINE.matcher(name).find() || TOBACCO.matcher(name).find() || ELECTRONICS.matcher(name).find()
                || KITCHEN.matcher(name).find() || CLOTHING.matcher(name).find() || GARDEN.matcher(name).find()) {
            return true;
        }

        // Ambiguous words require a specific department (e.g. coffee capsules, oil for a frying pan).
        return switch (path) {
            case "cupboard food/food supplements & vitamins", "bio products/superfoods & supplements",
                 "superfoods", "bio,organic/bio fitness", "moleqlar/liquids & drops",
                 "⚕ pharmacy ⚕/💪health & supplements 🛡" -> SUPPLEMENT.matcher(name).find();
            case "toys,funko pop & anime figures/various", "toys & collectibles/craft & activity kits" ->
                    TOY.matcher(name).find();
            case "monthly offers/home,office", "home & office/household essentials" -> FRYING_PAN.matcher(name).find();
            case "winter special (warm )", "winter special (warm)", "beach stuff" -> SHOES.matcher(name).find();
            default -> false;
        };
    }

    private static Pattern words(String alternatives) {
        return Pattern.compile("\\b(?:" + alternatives + ")\\b", Pattern.CASE_INSENSITIVE);
    }
}
