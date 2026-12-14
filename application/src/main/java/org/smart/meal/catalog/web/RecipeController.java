package org.smart.meal.catalog.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.CatalogReferences;
import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.Equipment;
import org.smart.meal.catalog.IngredientQueryService;
import org.smart.meal.catalog.IngredientRef;
import org.smart.meal.catalog.MealCategory;
import org.smart.meal.catalog.PageResponse;
import org.smart.meal.catalog.RecipeDetails;
import org.smart.meal.catalog.RecipeIngredientView;
import org.smart.meal.catalog.RecipeQueryService;
import org.smart.meal.catalog.RecipeSearchCriteria;
import org.smart.meal.catalog.RecipeStatus;
import org.smart.meal.catalog.RecipeSummary;
import org.smart.meal.catalog.Tag;
import org.smart.meal.i18n.AppLocale;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Recipe catalog REST API. The response language is taken from {@code Accept-Language}
 * (ru / en, default en); texts without a translation fall back to EN and then to the source language.
 * Parameter constraints are checked by Spring MVC built-in method validation (400 on violation).
 */
@RestController
@RequestMapping("/api/v1")
class RecipeController {

    private final RecipeQueryService queries;
    private final IngredientQueryService ingredients;

    RecipeController(RecipeQueryService queries, IngredientQueryService ingredients) {
        this.queries = queries;
        this.ingredients = ingredients;
    }

    @GetMapping("/recipes")
    ResponseEntity<PageResponse<RecipeSummary>> search(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(required = false) Cuisine cuisine,
            @RequestParam(required = false) MealCategory category,
            @RequestParam(name = "tag", required = false) Set<Tag> tags,
            @RequestParam(required = false) @Min(1) Integer maxCookTime,
            @RequestParam(name = "excludeEquipment", required = false) Set<Equipment> excludeEquipment,
            @RequestParam(name = "excludeAllergen", required = false) Set<Allergen> excludeAllergens,
            @RequestParam(required = false) RecipeStatus status,
            @RequestParam(defaultValue = "false") boolean includeDuplicates,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Locale locale) {
        RecipeSearchCriteria criteria = new RecipeSearchCriteria(query, cuisine, category, tags, maxCookTime,
                excludeEquipment, excludeAllergens, status, includeDuplicates);
        return localized(queries.search(criteria, AppLocale.from(locale), page, size));
    }

    @GetMapping("/recipes/{id}")
    ResponseEntity<RecipeDetails> get(@PathVariable UUID id, Locale locale) {
        return localized(queries.get(id, AppLocale.from(locale)));
    }

    @GetMapping("/recipes/{id}/ingredients")
    ResponseEntity<List<RecipeIngredientView>> ingredients(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "1") @Min(1) @Max(100) int servings,
            Locale locale) {
        return localized(queries.ingredients(id, AppLocale.from(locale), servings));
    }

    @GetMapping("/catalog/references")
    ResponseEntity<CatalogReferences> references(Locale locale) {
        return localized(queries.references(AppLocale.from(locale)));
    }

    /** Canonical ingredients by code, name or alias (e.g. to choose excluded ingredients). */
    @GetMapping("/ingredients")
    ResponseEntity<PageResponse<IngredientRef>> ingredients(
            @RequestParam(name = "q", required = false) @Size(max = 100) String query,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Locale locale) {
        return localized(ingredients.search(query, AppLocale.from(locale), page, size));
    }

    /** Responses depend on Accept-Language: tell caches about it. */
    private static <T> ResponseEntity<T> localized(T body) {
        return ResponseEntity.ok().header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE).body(body);
    }
}
