package org.smart.meal.planning.generator;

import java.util.List;

/** Variants of a day, best first. */
public record GeneratedDay(int dayNo, List<GeneratedVariant> variants) {

    public GeneratedDay {
        variants = List.copyOf(variants);
    }
}
