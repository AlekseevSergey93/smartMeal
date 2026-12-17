package org.smart.meal.pricing.scraper;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProductImportFilterTest {

    private static final String WOLT = "SKLAVENITIS_WOLT_YPSONAS";
    private final ProductImportFilter filter = new ProductImportFilter(List.of("Pets", "Home & Cleaning"),
            List.of("Baby & Special Diet / Baby Care"), List.of("Baby", "Laundry,Cleaning & Paper"),
            List.of("New", "Drinks"), List.of("Pantry"));

    @Test
    void comparesWholeSegmentsAndNormalizesSpacingAndCase() {
        assertThat(filter.excluded("ANY", "  home  & CLEANING / Dishwashing / Salt ")).isTrue();
        assertThat(filter.excluded("ANY", "Pets")).isTrue();
        assertThat(filter.excluded("ANY", "Pets Corner")).isFalse();
        assertThat(filter.excluded("ANY", "Pantry / Pets")).isFalse();
        assertThat(filter.excluded(WOLT, "Laundry, Cleaning & Paper")).isTrue();
        assertThat(filter.excluded(WOLT, "Baby/Wet Wipes")).isTrue();
        assertThat(filter.excluded(WOLT, "Baby / Children's Milk")).isTrue();
        assertThat(filter.excluded("METRO", "Baby / Wet Wipes")).isFalse();
        assertThat(filter.excluded("METRO", "Baby & Special Diet / BABY CARE")).isTrue();
        assertThat(filter.collection("Drinks")).isTrue();
        assertThat(filter.collection("Drinks / Juices")).isFalse();
    }

    @Test
    void reportsButAllowsUnknownCategories() {
        assertThat(filter.excluded("METRO", null)).isFalse();
        assertThat(filter.known(null)).isFalse();
        assertThat(filter.excluded("METRO", "Future")).isFalse();
        assertThat(filter.known("Future")).isFalse();
        assertThat(filter.known("PANTRY / Salt")).isTrue();
    }
}
