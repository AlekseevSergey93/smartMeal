package org.smart.meal.catalog;

import org.smart.meal.i18n.AppLocale;

import java.util.Optional;

/**
 * Dictionary matching of free texts (e.g. store product names) with canonical ingredients by names and
 * aliases in the given locale — the same rules as for recipe ingredient lines. A snapshot of the
 * dictionary: create one per batch with {@link IngredientQueryService#nameMatcher}.
 */
public interface IngredientNameMatcher {

    Optional<IngredientNameMatch> match(String text, AppLocale locale);
}
