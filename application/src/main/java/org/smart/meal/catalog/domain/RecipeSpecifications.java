package org.smart.meal.catalog.domain;

import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.MapJoin;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.smart.meal.catalog.Allergen;
import org.smart.meal.catalog.Equipment;
import org.smart.meal.catalog.RecipeSearchCriteria;
import org.smart.meal.catalog.RecipeStatus;
import org.smart.meal.catalog.Tag;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Translates {@link RecipeSearchCriteria} into a JPA specification. */
public final class RecipeSpecifications {

    private RecipeSpecifications() {
    }

    public static Specification<Recipe> matching(RecipeSearchCriteria c) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(c.status() != null
                    ? cb.equal(root.get("status"), c.status())
                    : cb.notEqual(root.get("status"), RecipeStatus.HIDDEN));
            if (!c.includeDuplicates()) {
                predicates.add(cb.isNull(root.get("duplicateOf")));
            }
            if (c.cuisine() != null) {
                predicates.add(cb.equal(root.get("cuisine"), c.cuisine()));
            }
            if (c.category() != null) {
                predicates.add(cb.equal(root.get("mealCategory"), c.category()));
            }
            if (c.maxCookTime() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("cookTimeMin"), c.maxCookTime()));
            }
            if (c.tags() != null) {
                for (Tag tag : c.tags()) {
                    predicates.add(cb.isMember(tag, root.<java.util.Set<Tag>>get("tags")));
                }
            }
            if (c.excludeEquipment() != null) {
                for (Equipment equipment : c.excludeEquipment()) {
                    predicates.add(cb.isNotMember(equipment, root.<java.util.Set<Equipment>>get("equipment")));
                }
            }
            if (c.excludeAllergens() != null) {
                for (Allergen allergen : c.excludeAllergens()) {
                    predicates.add(cb.isNotMember(allergen, root.<java.util.Set<Allergen>>get("allergens")));
                }
            }
            if (c.query() != null && !c.query().isBlank()) {
                // title in any locale; EXISTS keeps one row per recipe (no DISTINCT needed for paging)
                Subquery<UUID> titles = query.subquery(UUID.class);
                Root<Recipe> r = titles.from(Recipe.class);
                MapJoin<Recipe, String, RecipeText> text = r.joinMap("texts", JoinType.INNER);
                String pattern = "%" + escapeLike(c.query().trim().toLowerCase(Locale.ROOT)) + "%";
                titles.select(r.get("id")).where(
                        cb.equal(r.get("id"), root.get("id")),
                        cb.like(cb.lower(text.value().get("title")), pattern, '\\'));
                predicates.add(cb.exists(titles));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
