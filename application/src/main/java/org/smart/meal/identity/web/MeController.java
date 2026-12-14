package org.smart.meal.identity.web;

import jakarta.validation.Valid;
import org.smart.meal.catalog.IngredientRef;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.identity.AllergiesRequest;
import org.smart.meal.identity.AllergiesResponse;
import org.smart.meal.identity.ChangeLocaleRequest;
import org.smart.meal.identity.DailyTargetRequest;
import org.smart.meal.identity.DailyTargetResponse;
import org.smart.meal.identity.ExcludedCategoriesRequest;
import org.smart.meal.identity.ExcludedCategoriesResponse;
import org.smart.meal.identity.ExcludedIngredientsRequest;
import org.smart.meal.identity.PreferenceService;
import org.smart.meal.identity.PreferencesRequest;
import org.smart.meal.identity.PreferencesResponse;
import org.smart.meal.identity.ProfileRequest;
import org.smart.meal.identity.ProfileResponse;
import org.smart.meal.identity.ProfileService;
import org.smart.meal.identity.RestrictionService;
import org.smart.meal.identity.UserResponse;
import org.smart.meal.identity.UserService;
import org.smart.meal.identity.WeightEntry;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/** Data of the authenticated user: account, profile and goal, daily target, restrictions, preferences. */
@RestController
@RequestMapping("/api/v1/me")
class MeController {

    private final UserService users;
    private final ProfileService profiles;
    private final RestrictionService restrictions;
    private final PreferenceService preferences;

    MeController(UserService users, ProfileService profiles, RestrictionService restrictions,
                 PreferenceService preferences) {
        this.users = users;
        this.profiles = profiles;
        this.restrictions = restrictions;
        this.preferences = preferences;
    }

    @GetMapping
    UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return users.getUser(CurrentUser.id(jwt));
    }

    @PutMapping("/locale")
    UserResponse changeLocale(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ChangeLocaleRequest request) {
        return users.changeLocale(CurrentUser.id(jwt), request);
    }

    @GetMapping("/profile")
    ProfileResponse profile(@AuthenticationPrincipal Jwt jwt) {
        return profiles.getProfile(CurrentUser.id(jwt));
    }

    /** Creates or replaces the profile (including the goal); recalculates a non-manual daily target. */
    @PutMapping("/profile")
    ProfileResponse updateProfile(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ProfileRequest request) {
        return profiles.updateProfile(CurrentUser.id(jwt), request);
    }

    @GetMapping("/weight-history")
    List<WeightEntry> weightHistory(@AuthenticationPrincipal Jwt jwt) {
        return profiles.weightHistory(CurrentUser.id(jwt));
    }

    @GetMapping("/daily-target")
    DailyTargetResponse dailyTarget(@AuthenticationPrincipal Jwt jwt) {
        return profiles.getDailyTarget(CurrentUser.id(jwt));
    }

    /** Manual override of the daily target. */
    @PutMapping("/daily-target")
    DailyTargetResponse overrideDailyTarget(@AuthenticationPrincipal Jwt jwt,
                                            @Valid @RequestBody DailyTargetRequest request) {
        return profiles.overrideDailyTarget(CurrentUser.id(jwt), request);
    }

    /** Drops the manual override: the target is recalculated from the profile. */
    @DeleteMapping("/daily-target/override")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetDailyTarget(@AuthenticationPrincipal Jwt jwt) {
        profiles.resetDailyTarget(CurrentUser.id(jwt));
    }

    @GetMapping("/allergies")
    AllergiesResponse allergies(@AuthenticationPrincipal Jwt jwt) {
        return restrictions.getAllergies(CurrentUser.id(jwt));
    }

    @PutMapping("/allergies")
    AllergiesResponse replaceAllergies(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AllergiesRequest request) {
        return restrictions.replaceAllergies(CurrentUser.id(jwt), request);
    }

    /** Excluded ingredients with names in the Accept-Language locale. */
    @GetMapping("/excluded-ingredients")
    List<IngredientRef> excludedIngredients(@AuthenticationPrincipal Jwt jwt, Locale locale) {
        return restrictions.getExcludedIngredients(CurrentUser.id(jwt), AppLocale.from(locale));
    }

    @PutMapping("/excluded-ingredients")
    List<IngredientRef> replaceExcludedIngredients(@AuthenticationPrincipal Jwt jwt,
                                                   @Valid @RequestBody ExcludedIngredientsRequest request,
                                                   Locale locale) {
        return restrictions.replaceExcludedIngredients(CurrentUser.id(jwt), request, AppLocale.from(locale));
    }

    /** Excluded ingredient groups (e.g. MEAT, FISH, DAIRY). */
    @GetMapping("/excluded-ingredient-categories")
    ExcludedCategoriesResponse excludedCategories(@AuthenticationPrincipal Jwt jwt) {
        return restrictions.getExcludedCategories(CurrentUser.id(jwt));
    }

    @PutMapping("/excluded-ingredient-categories")
    ExcludedCategoriesResponse replaceExcludedCategories(@AuthenticationPrincipal Jwt jwt,
                                                         @Valid @RequestBody ExcludedCategoriesRequest request) {
        return restrictions.replaceExcludedCategories(CurrentUser.id(jwt), request);
    }

    @GetMapping("/preferences")
    PreferencesResponse preferences(@AuthenticationPrincipal Jwt jwt) {
        return preferences.getPreferences(CurrentUser.id(jwt));
    }

    @PutMapping("/preferences")
    PreferencesResponse updatePreferences(@AuthenticationPrincipal Jwt jwt,
                                          @Valid @RequestBody PreferencesRequest request) {
        return preferences.updatePreferences(CurrentUser.id(jwt), request);
    }
}
