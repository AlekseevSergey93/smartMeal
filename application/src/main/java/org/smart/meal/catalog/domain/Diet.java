package org.smart.meal.catalog.domain;

/** Diet class of an ingredient, used to compute VEGAN / VEGETARIAN tags. */
public enum Diet {
    VEGAN,
    /** Animal origin without slaughter: dairy, eggs, honey. */
    VEGETARIAN,
    /** Meat, fish, seafood and products made from them (broth, gelatin). */
    NON_VEGETARIAN
}
