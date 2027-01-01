package org.smart.meal.identity;

import org.smart.meal.identity.domain.DailyTarget;
import org.smart.meal.identity.domain.DailyTargetRepository;
import org.smart.meal.identity.domain.User;
import org.smart.meal.identity.domain.UserPreference;
import org.smart.meal.identity.domain.UserPreferenceRepository;
import org.smart.meal.identity.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Public API for the planning module (and later shopping/optimization): the user's daily target,
 * restrictions and preferences in one read. Preferences fall back to defaults until saved.
 */
@Service
@Transactional(readOnly = true)
public class UserPlanningQuery {

    private final UserRepository users;
    private final DailyTargetRepository targets;
    private final UserPreferenceRepository preferences;

    public UserPlanningQuery(UserRepository users, DailyTargetRepository targets,
                             UserPreferenceRepository preferences) {
        this.users = users;
        this.targets = targets;
        this.preferences = preferences;
    }

    /** @throws UserNotFoundException if there is no such user */
    public UserPlanningProfile get(UUID userId) {
        User user = users.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        Optional<DailyTarget> target = targets.findById(userId);
        UserPreference preference = preferences.findById(userId).orElseGet(() -> UserPreference.defaults(userId));

        return new UserPlanningProfile(
                userId,
                user.getLocale(),
                target.map(DailyTarget::toNutritionTarget).orElse(null),
                target.map(DailyTarget::isManual).orElse(false),
                user.getAllergies(),
                user.getExcludedIngredientIds(),
                user.getExcludedIngredientCategories(),
                preference.getCuisines(),
                preference.getMealsPerDay(),
                preference.getMaxStores(),
                preference.getVisitPenaltyEur(), preference.getWineTier());
    }
}
