package org.smart.meal.catalog.dedup;

import org.smart.meal.catalog.MealCategory;
import org.smart.meal.i18n.AppLocale;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Finds duplicate recipes (pure function, no I/O).
 * <ol>
 *     <li>Blocking: only recipes with the same meal category and the same main ingredient are compared.</li>
 *     <li>Duplicate: title trigram similarity &gt; title threshold AND Jaccard similarity of ingredient
 *     codes &gt; ingredients threshold AND the same non-staple ingredients. Titles are compared in a common locale, EN preferred
 *     (language-independent once recipes are translated). For originals in the same language,
 *     the source titles must also pass the title threshold.</li>
 *     <li>Borderline pairs (both similarities ≥ review threshold) go to manual review.</li>
 *     <li>Duplicates are grouped transitively; the most complete recipe of a group is canonical
 *     (ties: the oldest one).</li>
 * </ol>
 */
public class DuplicateDetector {

    private final DedupProperties properties;

    public DuplicateDetector(DedupProperties properties) {
        this.properties = properties;
    }

    public Result detect(List<Item> items, Set<String> stapleCodes) {
        Map<String, List<Item>> blocks = new LinkedHashMap<>();
        for (Item item : items) {
            if (item.category() != null && item.mainIngredient() != null) {
                blocks.computeIfAbsent(item.category() + "|" + item.mainIngredient(), k -> new ArrayList<>()).add(item);
            }
        }

        UnionFind groups = new UnionFind();
        List<ReviewPair> review = new ArrayList<>();
        for (List<Item> block : blocks.values()) {
            for (int i = 0; i < block.size(); i++) {
                for (int j = i + 1; j < block.size(); j++) {
                    Item a = block.get(i);
                    Item b = block.get(j);
                    Double title = titleSimilarity(a, b);
                    if (title == null) {
                        continue; // no common language: cannot compare titles until translated
                    }
                    double ingredients = jaccard(a.ingredientCodes(), b.ingredientCodes());
                    if (title > properties.titleThreshold() && ingredients > properties.ingredientsThreshold()
                            && sameNonStaples(a, b, stapleCodes) && sourceTitlesAgree(a, b)) {
                        groups.union(a.id(), b.id());
                    } else if (title >= properties.reviewThreshold() && ingredients >= properties.reviewThreshold()) {
                        review.add(new ReviewPair(a.id(), b.id(), title, ingredients));
                    }
                }
            }
        }

        Map<UUID, Item> byId = new HashMap<>();
        items.forEach(item -> byId.put(item.id(), item));
        List<DuplicateLink> links = new ArrayList<>();
        for (Set<UUID> group : groups.groups()) {
            Item canonical = group.stream().map(byId::get)
                    .min(Comparator.comparingInt(Item::completeness).reversed()
                            .thenComparing(Item::createdAt)
                            .thenComparing(Item::id))
                    .orElseThrow();
            group.stream()
                    .filter(id -> !id.equals(canonical.id()))
                    .sorted()
                    .forEach(id -> links.add(new DuplicateLink(id, canonical.id())));
        }
        return new Result(links, review);
    }

    // Even a single added product (e.g. chocolate in muffins) can distinguish two otherwise similar dishes.
    // Check before union so transitive links cannot hide a different shopping list.
    private static boolean sameNonStaples(Item a, Item b, Set<String> stapleCodes) {
        Set<String> first = new HashSet<>(a.ingredientCodes());
        Set<String> second = new HashSet<>(b.ingredientCodes());
        first.removeAll(stapleCodes);
        second.removeAll(stapleCodes);
        return first.equals(second);
    }

    // A translation can collapse two distinct names (e.g. sweet and sour cherry compotes).
    // Keep that match available for review without hiding either original.
    private boolean sourceTitlesAgree(Item a, Item b) {
        if (a.sourceLocale() != b.sourceLocale()) {
            return true;
        }
        String first = a.titles().get(a.sourceLocale());
        String second = b.titles().get(b.sourceLocale());
        return first != null && second != null
                && TrigramSimilarity.similarity(first, second) > properties.titleThreshold();
    }

    private static Double titleSimilarity(Item a, Item b) {
        String en1 = a.titles().get(AppLocale.EN);
        String en2 = b.titles().get(AppLocale.EN);
        if (en1 != null && en2 != null) {
            return TrigramSimilarity.similarity(en1, en2);
        }
        for (AppLocale locale : AppLocale.values()) {
            String t1 = a.titles().get(locale);
            String t2 = b.titles().get(locale);
            if (t1 != null && t2 != null) {
                return TrigramSimilarity.similarity(t1, t2);
            }
        }
        return null;
    }

    static double jaccard(Set<String> a, Set<String> b) {
        if (a.isEmpty() && b.isEmpty()) {
            return 0;
        }
        Set<String> intersection = new HashSet<>(a);
        intersection.retainAll(b);
        return (double) intersection.size() / (a.size() + b.size() - intersection.size());
    }

    /**
     * @param mainIngredient code of the main ingredient (protein), used for blocking
     * @param completeness   how complete the recipe data is (photos of steps, source kcal...)
     */
    public record Item(UUID id, MealCategory category, AppLocale sourceLocale,
                       Map<AppLocale, String> titles, Set<String> ingredientCodes,
                       String mainIngredient, int completeness, OffsetDateTime createdAt) {
    }

    public record DuplicateLink(UUID duplicateId, UUID canonicalId) {
    }

    public record ReviewPair(UUID first, UUID second, double titleSimilarity, double ingredientSimilarity) {
    }

    public record Result(List<DuplicateLink> duplicates, List<ReviewPair> review) {
    }

    private static final class UnionFind {

        private final Map<UUID, UUID> parent = new LinkedHashMap<>();

        void union(UUID a, UUID b) {
            UUID ra = find(a);
            UUID rb = find(b);
            if (!Objects.equals(ra, rb)) {
                parent.put(ra, rb);
            }
        }

        UUID find(UUID x) {
            parent.putIfAbsent(x, x);
            UUID root = x;
            while (!parent.get(root).equals(root)) {
                root = parent.get(root);
            }
            parent.put(x, root);
            return root;
        }

        List<Set<UUID>> groups() {
            Map<UUID, Set<UUID>> byRoot = new LinkedHashMap<>();
            for (UUID id : new ArrayList<>(parent.keySet())) {
                byRoot.computeIfAbsent(find(id), r -> new HashSet<>()).add(id);
            }
            return new ArrayList<>(byRoot.values());
        }
    }
}
