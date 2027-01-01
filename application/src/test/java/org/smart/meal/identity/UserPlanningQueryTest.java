package org.smart.meal.identity;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.Cuisine;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.catalog.IngredientRef;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.nutrition.ActivityLevel;
import org.smart.meal.nutrition.Goal;
import org.smart.meal.nutrition.Sex;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class UserPlanningQueryTest {

    @Autowired
    private UserService users;
    @Autowired
    private ProfileService profiles;
    @Autowired
    private RestrictionService restrictions;
    @Autowired
    private PreferenceService preferences;
    @Autowired
    private UserPlanningQuery query;

    @Test
    void newUserHasNoTargetAndDefaultPreferences() {
        UUID userId = register(AppLocale.EN);

        UserPlanningProfile profile = query.get(userId);

        assertThat(profile.locale()).isEqualTo(AppLocale.EN);
        assertThat(profile.target()).isEmpty();
        assertThat(profile.allergies()).isEmpty();
        assertThat(profile.excludedIngredientIds()).isEmpty();
        assertThat(profile.excludedIngredientCategories()).isEmpty();
        assertThat(profile.cuisines()).isEmpty();
        assertThat(profile.mealsPerDay()).isEqualTo(3);
        assertThat(profile.maxStores()).isEqualTo(2);
    }

    @Test
    void returnsTargetRestrictionsAndPreferences() {
        UUID userId = register(AppLocale.RU);
        profiles.updateProfile(userId, new ProfileRequest(Sex.MALE, LocalDate.now().minusYears(30),
                new BigDecimal("180"), new BigDecimal("80"), ActivityLevel.MODERATE, Goal.MAINTAIN));
        restrictions.replaceAllergies(userId, new AllergiesRequest(Set.of(Allergen.NUTS)));
        List<IngredientRef> excluded = restrictions.replaceExcludedIngredients(userId,
                new ExcludedIngredientsRequest(Set.of("garlic")), AppLocale.EN);
        restrictions.replaceExcludedCategories(userId, new ExcludedCategoriesRequest(Set.of(IngredientCategory.FISH)));
        preferences.updatePreferences(userId, new PreferencesRequest(Set.of(Cuisine.GREEK), 4, 3, new BigDecimal("2.50"), WineTier.PREMIUM));

        UserPlanningProfile profile = query.get(userId);

        assertThat(profile.locale()).isEqualTo(AppLocale.RU);
        assertThat(profile.target()).hasValueSatisfying(t -> assertThat(t.kcal()).isEqualTo(2759));
        assertThat(profile.manualTarget()).isFalse();
        assertThat(profile.allergies()).containsExactly(Allergen.NUTS);
        assertThat(profile.excludedIngredientIds()).containsExactly(excluded.getFirst().id());
        assertThat(profile.excludedIngredientCategories()).containsExactly(IngredientCategory.FISH);
        assertThat(profile.cuisines()).containsExactly(Cuisine.GREEK);
        assertThat(profile.wineTier()).isEqualTo(WineTier.PREMIUM);
        assertThat(profile.mealsPerDay()).isEqualTo(4);
        assertThat(profile.visitPenaltyEur()).isEqualByComparingTo("2.50");
    }

    @Test
    @Transactional
    @Sql(statements = {
            "CREATE TEMP TABLE user_preference (max_stores INT CHECK (max_stores >= 1), updated_at TIMESTAMPTZ)",
            "INSERT INTO user_preference(max_stores) VALUES (1), (2), (5), (6), (10)"
    })
    @Sql("/db/migration/V20__limit_purchase_stores.sql")
    void migratesExistingStoreLimitsAndRejectsHigherValues(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForList("SELECT max_stores FROM user_preference ORDER BY max_stores", Integer.class))
                .containsExactly(1, 2, 5, 5, 5);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO user_preference(max_stores) VALUES (6)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void failsForUnknownUser() {
        assertThatThrownBy(() -> query.get(UUID.randomUUID())).isInstanceOf(UserNotFoundException.class);
    }

    private UUID register(AppLocale locale) {
        return users.createUser(new CreateUserRequest("planner-" + UUID.randomUUID() + "@example.com",
                "secret-password", null), locale).id();
    }
}
