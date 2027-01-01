package org.smart.meal.identity;

import org.smart.meal.catalog.Cuisine;
import org.smart.meal.identity.domain.UserPreference;
import org.smart.meal.identity.domain.UserPreferenceRepository;
import org.smart.meal.identity.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.UUID;

/** Menu and shopping preferences; defaults are returned until the user saves their own. */
@Service
public class PreferenceService {

    private final UserRepository users;
    private final UserPreferenceRepository preferences;

    public PreferenceService(UserRepository users, UserPreferenceRepository preferences) {
        this.users = users;
        this.preferences = preferences;
    }

    @Transactional(readOnly = true)
    public PreferencesResponse getPreferences(UUID userId) {
        requireUser(userId);
        return toResponse(preferences.findById(userId).orElseGet(() -> UserPreference.defaults(userId)));
    }

    @Transactional
    public PreferencesResponse updatePreferences(UUID userId, PreferencesRequest request) {
        requireUser(userId);
        UserPreference preference = preferences.findById(userId).orElseGet(() -> UserPreference.defaults(userId));
        preference.update(request.cuisines(), request.mealsPerDay(), request.maxStores(), request.visitPenaltyEur());
        if (request.wineTier() != null) {
            preference.preferWine(request.wineTier());
        }
        return toResponse(preferences.save(preference));
    }

    private void requireUser(UUID userId) {
        if (!users.existsById(userId)) {
            throw new UserNotFoundException(userId);
        }
    }

    private static PreferencesResponse toResponse(UserPreference preference) {
        return new PreferencesResponse(
                preference.getCuisines().isEmpty() ? EnumSet.noneOf(Cuisine.class) : EnumSet.copyOf(preference.getCuisines()),
                preference.getMealsPerDay(),
                preference.getMaxStores(),
                preference.getVisitPenaltyEur(), preference.getWineTier());
    }
}
