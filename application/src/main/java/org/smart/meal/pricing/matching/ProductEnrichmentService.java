package org.smart.meal.pricing.matching;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.IngredientQueryService;
import org.smart.meal.catalog.IngredientRef;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.i18n.TranslationService;
import org.smart.meal.pricing.MatchStatus;
import org.smart.meal.pricing.ProductClassifier;
import org.smart.meal.pricing.StoreNotFoundException;
import org.smart.meal.pricing.domain.Store;
import org.smart.meal.pricing.domain.StoreRepository;
import org.smart.meal.pricing.domain.WineSelection;
import org.smart.meal.pricing.matching.ProductMatcher.Candidate;
import org.smart.meal.pricing.scraper.ProductImportFilter;
import org.smart.meal.pricing.sync.PricingProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Policy "new products — translate and match" (event storming): after a sync, products of the store without
 * an English name are translated (EL→EN, cached by the hash of the name), products never matched
 * ({@code match_status IS NULL}) are matched with ingredients. After the dictionary changes, {@link #rematch()}
 * matches the automatic decisions again. Manual decisions are never touched; products of non-food categories
 * are not matched.
 */
@Service
public class ProductEnrichmentService {

    private static final Logger log = LoggerFactory.getLogger(ProductEnrichmentService.class);

    private final ReentrantLock lock = new ReentrantLock();

    private final JdbcTemplate jdbc;
    private final StoreRepository stores;
    private final TranslationService translations;
    private final IngredientQueryService ingredients;
    private final ProductClassifier classifier;
    private final PricingProperties properties;
    private final ProductImportFilter filter;

    public ProductEnrichmentService(JdbcTemplate jdbc, StoreRepository stores, TranslationService translations,
                                    IngredientQueryService ingredients, ProductClassifier classifier,
                                    PricingProperties properties, ProductImportFilter filter) {
        this.jdbc = jdbc;
        this.stores = stores;
        this.translations = translations;
        this.ingredients = ingredients;
        this.classifier = classifier;
        this.properties = properties;
        this.filter = filter;
    }

    /**
     * Runs are serialized: concurrent runs (listeners of syncs of several stores, a redelivered event) would
     * update the same rows in different order and deadlock. One lock per JVM is enough for the single
     * instance of the monolith (ADR-1); several instances would need a database lock.
     */
    public Result enrich(UUID storeId) {
        lock.lock();
        try {
            Store store = stores.findById(storeId)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown store " + storeId));
            int translated = translate(store);
            int[] matched = match(store);
            Result result = new Result(translated, matched[0], matched[1]);
            log.info("Store {}: {}", store.getCode(), result);
            return result;
        } finally {
            lock.unlock();
        }
    }

    /** English names: copied for English sources, otherwise machine translated (cached by the name hash). */
    private int translate(Store store) {
        AppLocale source = store.sourceLocale();
        if (source == AppLocale.EN) {
            return jdbc.update("""
                    UPDATE store_product SET name_en = name_original
                    WHERE store_id = ? AND name_en IS NULL AND NOT is_deleted""", store.getId());
        }
        List<Untranslated> products = jdbc.query("""
                        SELECT id, name_original FROM store_product
                        WHERE store_id = ? AND name_en IS NULL AND NOT is_deleted ORDER BY id""",
                (rs, row) -> new Untranslated(rs.getObject("id", UUID.class), rs.getString("name_original")),
                store.getId());
        if (products.isEmpty()) {
            return 0;
        }
        List<Optional<String>> names = translations.translate(
                products.stream().map(Untranslated::name).toList(), source, AppLocale.EN);
        List<Object[]> updates = new ArrayList<>();
        for (int i = 0; i < products.size(); i++) {
            UUID id = products.get(i).id();
            names.get(i).filter(n -> !n.isBlank()).ifPresent(n -> updates.add(new Object[]{n, id}));
        }
        return Arrays.stream(jdbc.batchUpdate("UPDATE store_product SET name_en = ? WHERE id = ? AND name_en IS NULL",
                updates)).sum();
    }

    /**
     * Matches again the automatically matched products ({@code AUTO}, {@code PENDING}) of all stores, e.g. after
     * the ingredient dictionary was extended: the same policy as for new products, manual decisions
     * ({@code CONFIRMED}, {@code REJECTED}), products never matched and deleted products are not touched. Only
     * changed decisions are written, so a repeated run changes nothing. Prices and availability derived from the
     * matches are not recalculated here.
     */
    public RematchResult rematch() {
        return rematch(null);
    }

    /** Restrict a pilot to one store. An unknown or empty code must never start a full run. */
    public RematchResult rematch(String storeCode) {
        lock.lock();
        try {
            int products = 0;
            int changed = 0;
            int auto = 0;
            int pending = 0;
            List<Store> selected = storeCode == null ? stores.findAll()
                    : List.of(stores.findByCode(storeCode.strip().toUpperCase(Locale.ROOT))
                            .orElseThrow(() -> new StoreNotFoundException(storeCode)));
            ProductMatcher matcher = matcher();
            for (Store store : selected) {
                List<Unmatched> matched = candidates(store, "match_status IN ('AUTO', 'PENDING')");
                if (matched.isEmpty()) {
                    continue;
                }
                List<MatchDecision> decisions = decide(store, matched, matcher);
                // the status guard: a decision taken meanwhile by moderation wins
                int[] updated = jdbc.batchUpdate("""
                        UPDATE store_product SET ingredient_id = ?, match_confidence = ?, match_status = ?
                        WHERE id = ? AND NOT is_deleted AND match_status IN ('AUTO', 'PENDING')
                          AND (ingredient_id, match_confidence, match_status)
                              IS DISTINCT FROM (?::uuid, ?::numeric, ?::varchar)""",
                        updates(matched, decisions, true));
                products += matched.size();
                for (int i = 0; i < updated.length; i++) {
                    if (updated[i] > 0) {
                        changed++;
                    }
                    if (decisions.get(i).status() == MatchStatus.AUTO) {
                        auto++;
                    } else {
                        pending++;
                    }
                }
            }
            RematchResult result = new RematchResult(products, changed, auto, pending);
            log.info("Products matched again: {}", result);
            return result;
        } finally {
            lock.unlock();
        }
    }

    /** Matches products never matched; returns {auto, pending}. */
    private int[] match(Store store) {
        List<Unmatched> products = candidates(store, "match_status IS NULL");
        if (products.isEmpty()) {
            return new int[]{0, 0};
        }
        List<MatchDecision> decisions = decide(store, products, matcher());
        // match_status IS NULL: a decision taken meanwhile by moderation wins
        int[] updated = jdbc.batchUpdate("""
                UPDATE store_product SET ingredient_id = ?, match_confidence = ?, match_status = ?
                WHERE id = ? AND NOT is_deleted AND match_status IS NULL
                  AND (name_original, brand, category) IS NOT DISTINCT FROM (?, ?, ?)""",
                updates(products, decisions, false));
        int auto = 0;
        int pending = 0;
        for (int i = 0; i < updated.length; i++) {
            if (updated[i] > 0 && decisions.get(i).status() == MatchStatus.AUTO) {
                auto++;
            } else if (updated[i] > 0) {
                pending++;
            }
        }
        return new int[]{auto, pending};
    }

    /**
     * Active products of the store in the given match state, except non-food: it is not matched at all and
     * stays out of the moderation queue.
     */
    private List<Unmatched> candidates(Store store, String matchState) {
        return jdbc.query("SELECT id, name_original, name_en, brand, category FROM store_product "
                                + "WHERE store_id = ? AND " + matchState + " AND NOT is_deleted ORDER BY id",
                        (rs, row) -> new Unmatched(rs.getObject("id", UUID.class), rs.getString("name_original"),
                                rs.getString("name_en"), rs.getString("brand"), rs.getString("category")),
                        store.getId()).stream()
                // Wine selection runs at the snapshot boundary, with pack, stock and price information.
                .filter(p -> WineSelection.code(p.category(), p.nameOriginal()) == null)
                .filter(p -> !filter.excluded(store.getCode(), p.category(), p.nameOriginal()))
                .toList();
    }

    /** Decisions by the dictionary rules, the classifier is asked only where the rules are not sure. */
    private List<MatchDecision> decide(Store store, List<Unmatched> products, ProductMatcher matcher) {
        if (products.isEmpty()) {
            return List.of();
        }
        List<Optional<Candidate>> byRules = new ArrayList<>(products.size());
        List<Integer> uncertain = new ArrayList<>();
        for (int i = 0; i < products.size(); i++) {
            Unmatched product = products.get(i);
            // Other alcoholic cards on legacy wine shelves stay pending until the next complete sync.
            if ((WineSelection.shelf(product.category()) && !ProductImportFilter.alcoholFree(product.nameOriginal()))
                    || GroceryRules.unsuitable(product.nameOriginal(), product.brand(), product.category())
                    || !product.nameOriginal().equals(product.text()) && GroceryRules.unsuitable(product.text(), null, null)) {
                byRules.add(Optional.empty());
                continue;
            }
            AppLocale locale = product.nameEn() != null ? AppLocale.EN : store.sourceLocale();
            Optional<Candidate> candidate = matcher.byRules(product.text(), product.brand(), locale, product.category());
            byRules.add(candidate);
            if (!matcher.sure(candidate)) {
                uncertain.add(i);
            }
        }
        Map<Integer, Candidate> byClassifier = classify(products, uncertain);

        List<MatchDecision> decisions = new ArrayList<>(products.size());
        for (int i = 0; i < products.size(); i++) {
            decisions.add(matcher.decide(byRules.get(i), Optional.ofNullable(byClassifier.get(i))));
        }
        return decisions;
    }

    /** Matcher over the current ingredient dictionary (read from the database on every call). */
    private ProductMatcher matcher() {
        Map<String, UUID> reviewed = ingredients.findByCodes(ReviewedProducts.codes(), AppLocale.EN).stream()
                .collect(Collectors.toMap(IngredientRef::code, IngredientRef::id));
        return new ProductMatcher(ingredients.nameMatcher(AppLocale.BASE), properties.matching().autoThreshold(), reviewed);
    }

    /**
     * Batch arguments {ingredient, confidence, status, product id}; with {@code compare} the decision is
     * repeated for the {@code IS DISTINCT FROM} condition.
     */
    private static List<Object[]> updates(List<Unmatched> products, List<MatchDecision> decisions, boolean compare) {
        List<Object[]> updates = new ArrayList<>(products.size());
        for (int i = 0; i < products.size(); i++) {
            MatchDecision decision = decisions.get(i);
            BigDecimal confidence = decision.ingredientId() == null ? null
                    : BigDecimal.valueOf(decision.confidence()).setScale(3, RoundingMode.HALF_UP);
            String status = decision.status().name();
            UUID id = products.get(i).id();
            updates.add(compare
                    ? new Object[]{decision.ingredientId(), confidence, status, id,
                            decision.ingredientId(), confidence, status}
                    : new Object[]{decision.ingredientId(), confidence, status, id,
                            products.get(i).nameOriginal(), products.get(i).brand(), products.get(i).category()});
        }
        return updates;
    }

    /** Classifier candidates of the products the rules are not sure about, by product index. */
    private Map<Integer, Candidate> classify(List<Unmatched> products, List<Integer> indexes) {
        if (indexes.isEmpty()) {
            return Map.of();
        }
        List<Optional<ProductClassifier.Classification>> results =
                classifier.classify(indexes.stream().map(i -> products.get(i).text()).toList());
        if (results.size() != indexes.size()) {
            throw new IllegalStateException("Classifier returned " + results.size() + " results for "
                    + indexes.size() + " products");
        }
        Set<String> codes = results.stream().flatMap(Optional::stream)
                .map(ProductClassifier.Classification::ingredientCode).collect(Collectors.toSet());
        Map<String, UUID> idsByCode = ingredients.findByCodes(codes, AppLocale.BASE).stream()
                .collect(Collectors.toMap(IngredientRef::code, IngredientRef::id));
        Map<Integer, Candidate> candidates = new HashMap<>();
        for (int i = 0; i < indexes.size(); i++) {
            int index = indexes.get(i);
            results.get(i)
                    .filter(c -> idsByCode.containsKey(c.ingredientCode()) && c.confidence() >= 0 && c.confidence() <= 1)
                    .filter(c -> GroceryRules.compatible(c.ingredientCode(), products.get(index).text(),
                            products.get(index).category()))
                    .ifPresent(c -> candidates.put(index, new Candidate(idsByCode.get(c.ingredientCode()), c.confidence())));
        }
        return candidates;
    }

    private record Untranslated(UUID id, String name) {
    }

    private record Unmatched(UUID id, String nameOriginal, String nameEn, String brand, String category) {

        /** The English name when there is one: the dictionary and the classifier know English best. */
        String text() {
            return nameEn != null ? nameEn : nameOriginal;
        }
    }

    /**
     * @param translated products that got an English name
     * @param auto       matched automatically
     * @param pending    sent to moderation
     */
    public record Result(int translated, int auto, int pending) {
    }

    /**
     * @param products automatically matched products considered (non-food excluded)
     * @param changed  products whose ingredient, confidence or status changed
     * @param auto     products now matched automatically
     * @param pending  products now waiting for moderation
     */
    public record RematchResult(int products, int changed, int auto, int pending) {
    }
}
