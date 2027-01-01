package org.smart.meal.catalog;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestRecipes;
import org.smart.meal.TestcontainersConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RecipeCandidateQueryTest {

    @Autowired
    private RecipeCandidateQuery query;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void onlyActiveCanonicalAvailableRecipesMatchingRestrictions() {
        TestRecipes recipes = new TestRecipes(jdbc);
        UUID plain = recipes.recipe("MAIN", 600).availability("1").insert();
        UUID availabilityUnknown = recipes.recipe("MAIN", 600).insert();
        UUID available = recipes.recipe("MAIN", 600).availability("0.9").insert();
        UUID unavailable = recipes.recipe("MAIN", 600).availability("0.5").insert();
        UUID imported = recipes.recipe("MAIN", 600).status("IMPORTED").insert();
        UUID duplicate = recipes.recipe("MAIN", 600).duplicateOf(plain).insert();
        UUID withEggs = recipes.recipe("MAIN", 600).ingredients("egg").allergens("EGGS").insert();
        UUID withChicken = recipes.recipe("MAIN", 600).ingredients("chicken_breast").insert();
        UUID withRice = recipes.recipe("MAIN", 600).ingredients("rice").insert();
        UUID italian = recipes.recipe("MAIN", 600).cuisine("ITALIAN").insert();
        UUID soup = recipes.recipe("SOUP", 300).insert();
        Set<UUID> all = Set.of(plain, availabilityUnknown, available, unavailable, imported, duplicate, withEggs,
                withChicken, withRice, italian, soup);

        assertThat(ids(new RecipeCandidateFilter(null, null, null, null, null, new BigDecimal("0.8"), all)))
                .containsExactlyInAnyOrder(plain, available);
        assertThat(ids(new RecipeCandidateFilter(null, null, null, null, null, BigDecimal.ONE, all)))
                .containsExactly(plain);

        assertThat(ids(new RecipeCandidateFilter(Set.of(MealCategory.SOUP), null, null, null, null, null, all)))
                .containsExactly(soup);
        assertThat(ids(new RecipeCandidateFilter(null, Set.of(Cuisine.ITALIAN), null, null, null, null, all)))
                .containsExactly(italian);

        Set<UUID> restricted = ids(new RecipeCandidateFilter(null, null, Set.of(Allergen.EGGS),
                Set.of(recipes.ingredientId("rice")), Set.of(IngredientCategory.MEAT), null, all));
        assertThat(restricted).doesNotContain(withEggs, withRice, withChicken).contains(plain, unavailable);
    }

    @Test
    void catalogOnlyRecipesCannotBePlannedEvenByIdOrExplicitCategory() {
        TestRecipes recipes = new TestRecipes(jdbc);
        Set<MealCategory> excluded = Set.of(MealCategory.SAUCE, MealCategory.MARINADE,
                MealCategory.PRESERVE, MealCategory.DRINK);
        Set<UUID> catalog = excluded.stream().map(c -> recipes.recipe(c.name(), 150).insert())
                .collect(java.util.stream.Collectors.toSet());
        assertThat(ids(new RecipeCandidateFilter(null, null, null, null, null, null, catalog))).isEmpty();
        assertThat(ids(new RecipeCandidateFilter(excluded, null, null, null, null, null, catalog))).isEmpty();
        UUID snack = recipes.recipe("SNACK", 150).insert();
        catalog.add(snack);
        assertThat(ids(new RecipeCandidateFilter(Set.of(MealCategory.SNACK, MealCategory.SAUCE), null,
                null, null, null, null, catalog))).containsExactly(snack);
    }

    @Test
    void excludingAlcoholCoversCookingWinesAndSpiritsButNotAlcoholFreeProducts() {
        TestRecipes recipes = new TestRecipes(jdbc);
        UUID red = recipes.recipe("MAIN", 420).ingredients("wine_red_dry").insert();
        UUID white = recipes.recipe("MAIN", 420).ingredients("wine_white_dry").insert();
        UUID rum = recipes.recipe("DESSERT", 200).ingredients("rum").insert();
        UUID cider = recipes.recipe("MAIN", 430).ingredients("cider_alcohol_free").insert();
        assertThat(ids(new RecipeCandidateFilter(null, null, null, null, Set.of(IngredientCategory.ALCOHOL),
                null, Set.of(red, white, rum, cider)))).containsExactly(cider);
    }

    @Test
    void candidateCarriesCategoryCuisineAndPortionNutrition() {
        UUID id = new TestRecipes(jdbc).recipe("BREAKFAST", 400).insert();

        RecipeCandidate candidate = query.find(new RecipeCandidateFilter(null, null, null, null, null, null,
                Set.of(id))).getFirst();

        assertThat(candidate.category()).isEqualTo(MealCategory.BREAKFAST);
        assertThat(candidate.cuisine()).isEqualTo(Cuisine.GREEK);
        assertThat(candidate.nutrition().kcal()).isEqualByComparingTo("400");
        assertThat(candidate.nutrition().protein()).isEqualByComparingTo("24");
    }

    private Set<UUID> ids(RecipeCandidateFilter filter) {
        return Set.copyOf(query.find(filter).stream().map(RecipeCandidate::id).toList());
    }
}
