package org.smart.meal.identity;

import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.IngredientCategory;
import org.smart.meal.catalog.IngredientQueryService;
import org.smart.meal.catalog.IngredientRef;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.identity.domain.User;
import org.smart.meal.identity.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Allergies, excluded ingredients and excluded ingredient groups: recipes containing them are never
 * planned for the user.
 */
@Service
public class RestrictionService {

    private final UserRepository users;
    private final IngredientQueryService ingredients;

    public RestrictionService(UserRepository users, IngredientQueryService ingredients) {
        this.users = users;
        this.ingredients = ingredients;
    }

    @Transactional(readOnly = true)
    public AllergiesResponse getAllergies(UUID userId) {
        return toResponse(find(userId).getAllergies());
    }

    @Transactional
    public AllergiesResponse replaceAllergies(UUID userId, AllergiesRequest request) {
        User user = find(userId);
        user.replaceAllergies(request.allergens());
        return toResponse(user.getAllergies());
    }

    @Transactional(readOnly = true)
    public List<IngredientRef> getExcludedIngredients(UUID userId, AppLocale locale) {
        return ingredients.findByIds(find(userId).getExcludedIngredientIds(), locale);
    }

    /** Replaces the exclusions; fails without changes if any code is unknown. */
    @Transactional
    public List<IngredientRef> replaceExcludedIngredients(UUID userId, ExcludedIngredientsRequest request,
                                                          AppLocale locale) {
        User user = find(userId);
        List<IngredientRef> found = ingredients.findByCodes(request.ingredientCodes(), locale);
        if (found.size() != request.ingredientCodes().size()) {
            Set<String> unknown = new TreeSet<>(request.ingredientCodes());
            found.forEach(ref -> unknown.remove(ref.code()));
            throw new UnknownIngredientException(unknown);
        }
        user.replaceExcludedIngredients(found.stream().map(IngredientRef::id).collect(Collectors.toSet()));
        return found;
    }

    @Transactional(readOnly = true)
    public ExcludedCategoriesResponse getExcludedCategories(UUID userId) {
        return toCategoriesResponse(find(userId).getExcludedIngredientCategories());
    }

    @Transactional
    public ExcludedCategoriesResponse replaceExcludedCategories(UUID userId, ExcludedCategoriesRequest request) {
        User user = find(userId);
        user.replaceExcludedIngredientCategories(request.categories());
        return toCategoriesResponse(user.getExcludedIngredientCategories());
    }

    private User find(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }

    private static AllergiesResponse toResponse(Set<Allergen> allergens) {
        return new AllergiesResponse(allergens.isEmpty() ? EnumSet.noneOf(Allergen.class) : EnumSet.copyOf(allergens));
    }

    private static ExcludedCategoriesResponse toCategoriesResponse(Set<IngredientCategory> categories) {
        return new ExcludedCategoriesResponse(
                categories.isEmpty() ? EnumSet.noneOf(IngredientCategory.class) : EnumSet.copyOf(categories));
    }
}
