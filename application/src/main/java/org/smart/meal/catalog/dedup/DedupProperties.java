package org.smart.meal.catalog.dedup;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Duplicate detection thresholds (docs/domain/recipe.md).
 *
 * @param titleThreshold       trigram similarity of titles above which recipes can be duplicates
 * @param ingredientsThreshold Jaccard similarity of ingredient codes above which recipes can be duplicates
 * @param reviewThreshold      pairs not recognised as duplicates but with both similarities at least
 *                             this high go to manual review
 */
@ConfigurationProperties(prefix = "smartmeal.catalog.dedup")
public record DedupProperties(
        @DefaultValue("0.7") double titleThreshold,
        @DefaultValue("0.8") double ingredientsThreshold,
        @DefaultValue("0.6") double reviewThreshold
) {
}
