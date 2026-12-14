package org.smart.meal.planning.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.planning.AlternativeResponse;
import org.smart.meal.planning.GenerateMealPlanRequest;
import org.smart.meal.planning.MealPlanResponse;
import org.smart.meal.planning.MealPlanService;
import org.smart.meal.planning.MealPlanSummary;
import org.smart.meal.planning.SelectVariantRequest;
import org.smart.meal.planning.SetMealRequest;
import org.smart.meal.planning.VariantResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Meal plans of the authenticated user. Recipe texts follow {@code Accept-Language}.
 * Changes are allowed while the plan is {@code DRAFT}.
 */
@RestController
@RequestMapping("/api/v1/meal-plans")
class MealPlanController {

    private final MealPlanService plans;

    MealPlanController(MealPlanService plans) {
        this.plans = plans;
    }

    @PostMapping
    ResponseEntity<MealPlanResponse> generate(@AuthenticationPrincipal Jwt jwt,
                                              @Valid @RequestBody GenerateMealPlanRequest request, Locale locale) {
        return localized(HttpStatus.CREATED, plans.generate(CurrentUser.id(jwt), request, AppLocale.from(locale)));
    }

    @GetMapping
    List<MealPlanSummary> list(@AuthenticationPrincipal Jwt jwt) {
        return plans.list(CurrentUser.id(jwt));
    }

    @GetMapping("/{planId}")
    ResponseEntity<MealPlanResponse> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId, Locale locale) {
        return localized(HttpStatus.OK, plans.get(CurrentUser.id(jwt), planId, AppLocale.from(locale)));
    }

    @PutMapping("/{planId}/days/{dayNo}/selected-variant")
    ResponseEntity<MealPlanResponse> selectVariant(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId,
                                                   @PathVariable int dayNo,
                                                   @Valid @RequestBody SelectVariantRequest request, Locale locale) {
        return localized(HttpStatus.OK, plans.selectVariant(CurrentUser.id(jwt), planId, dayNo, request.variantNo(),
                AppLocale.from(locale)));
    }

    /** Manual mode: an empty selected variant of the day, filled meal by meal. */
    @PostMapping("/{planId}/days/{dayNo}/variants")
    ResponseEntity<VariantResponse> addManualVariant(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId,
                                                     @PathVariable int dayNo, Locale locale) {
        return localized(HttpStatus.CREATED, plans.addManualVariant(CurrentUser.id(jwt), planId, dayNo,
                AppLocale.from(locale)));
    }

    @GetMapping("/{planId}/days/{dayNo}/variants/{variantNo}/meals/{mealNo}/alternatives")
    ResponseEntity<List<AlternativeResponse>> alternatives(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId,
                                                           @PathVariable int dayNo, @PathVariable int variantNo,
                                                           @PathVariable int mealNo,
                                                           @RequestParam(required = false) @Min(1) @Max(50) Integer limit,
                                                           Locale locale) {
        return localized(HttpStatus.OK, plans.alternatives(CurrentUser.id(jwt), planId, dayNo, variantNo, mealNo, limit,
                AppLocale.from(locale)));
    }

    /** Replaces the meal (or fills an empty position of a manual day). */
    @PutMapping("/{planId}/days/{dayNo}/variants/{variantNo}/meals/{mealNo}")
    ResponseEntity<VariantResponse> setMeal(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId,
                                            @PathVariable int dayNo, @PathVariable int variantNo,
                                            @PathVariable int mealNo, @Valid @RequestBody SetMealRequest request,
                                            Locale locale) {
        return localized(HttpStatus.OK, plans.setMeal(CurrentUser.id(jwt), planId, dayNo, variantNo, mealNo, request,
                AppLocale.from(locale)));
    }

    @DeleteMapping("/{planId}/days/{dayNo}/variants/{variantNo}/meals/{mealNo}")
    ResponseEntity<VariantResponse> removeMeal(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId,
                                               @PathVariable int dayNo, @PathVariable int variantNo,
                                               @PathVariable int mealNo, Locale locale) {
        return localized(HttpStatus.OK, plans.removeMeal(CurrentUser.id(jwt), planId, dayNo, variantNo, mealNo,
                AppLocale.from(locale)));
    }

    /** Confirms the plan and publishes {@code MealPlanSelected}. */
    @PostMapping("/{planId}/confirm")
    ResponseEntity<MealPlanResponse> confirm(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId,
                                             Locale locale) {
        return localized(HttpStatus.OK, plans.confirm(CurrentUser.id(jwt), planId, AppLocale.from(locale)));
    }

    private static <T> ResponseEntity<T> localized(HttpStatus status, T body) {
        return ResponseEntity.status(status).header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE).body(body);
    }
}
