package org.smart.meal.catalog;

import java.util.Set;

/** A recipe can appear in the catalog without being a standalone meal. */
public enum MealCategory {
    BREAKFAST,
    SOUP,
    MAIN,
    SALAD,
    SNACK,
    DESSERT,
    DRINK,
    SAUCE,
    MARINADE,
    PRESERVE;

    public static final Set<MealCategory> STANDALONE = Set.of(BREAKFAST, SOUP, MAIN, SALAD, SNACK, DESSERT);
}
