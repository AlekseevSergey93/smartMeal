package org.smart.meal.pricing;

import org.smart.meal.catalog.IngredientQueryService;
import org.smart.meal.catalog.IngredientRef;
import org.smart.meal.catalog.PageResponse;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.pricing.domain.StoreProduct;
import org.smart.meal.pricing.domain.StoreProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Manual moderation of product ↔ ingredient matches (FR-46): uncertain ({@code PENDING}) matches are
 * confirmed with an ingredient or rejected. Manual decisions are never changed by automatic matching.
 */
@Service
@Transactional
public class ProductMatchModerationService {

    private final StoreProductRepository products;
    private final IngredientQueryService ingredients;

    public ProductMatchModerationService(StoreProductRepository products, IngredientQueryService ingredients) {
        this.products = products;
        this.ingredients = ingredients;
    }

    /** Active products in the given state: with a suggestion first, the most confident first. */
    @Transactional(readOnly = true)
    public PageResponse<ProductMatchView> list(MatchStatus status, AppLocale locale, int page, int size) {
        Page<StoreProduct> found = products.findForModeration(status, PageRequest.of(page, size));
        Map<UUID, IngredientRef> names = ingredientRefs(found.getContent().stream()
                .map(StoreProduct::getIngredientId).filter(Objects::nonNull).collect(Collectors.toSet()), locale);
        List<ProductMatchView> views = found.getContent().stream().map(p -> view(p, names)).toList();
        return new PageResponse<>(views, found.getNumber(), found.getSize(), found.getTotalElements(),
                found.getTotalPages());
    }

    /** {@code CONFIRMED} with the given or the suggested ingredient, or {@code REJECTED}. */
    public ProductMatchView decide(UUID productId, MatchDecisionRequest decision, AppLocale locale) {
        StoreProduct product = products.findById(productId)
                .orElseThrow(() -> new StoreProductNotFoundException(productId));
        switch (decision.status()) {
            case CONFIRMED -> product.confirm(ingredientToConfirm(product, decision.ingredientCode()));
            case REJECTED -> product.reject();
            default -> throw new InvalidMatchDecisionException(
                    "A match can only be CONFIRMED or REJECTED, not " + decision.status());
        }
        Set<UUID> ids = product.getIngredientId() == null ? Set.of() : Set.of(product.getIngredientId());
        return view(product, ingredientRefs(ids, locale));
    }

    private UUID ingredientToConfirm(StoreProduct product, String ingredientCode) {
        if (ingredientCode == null || ingredientCode.isBlank()) {
            if (product.getIngredientId() == null) {
                throw new InvalidMatchDecisionException("Product " + product.getId()
                        + " has no suggested ingredient: give ingredientCode");
            }
            return product.getIngredientId();
        }
        return ingredients.findByCodes(List.of(ingredientCode.strip()), AppLocale.BASE).stream()
                .findFirst()
                .map(IngredientRef::id)
                .orElseThrow(() -> new InvalidMatchDecisionException("Unknown ingredient: " + ingredientCode));
    }

    private Map<UUID, IngredientRef> ingredientRefs(Set<UUID> ids, AppLocale locale) {
        return ingredients.findByIds(ids, locale).stream()
                .collect(Collectors.toMap(IngredientRef::id, Function.identity()));
    }

    private static ProductMatchView view(StoreProduct p, Map<UUID, IngredientRef> ingredientsById) {
        IngredientRef ingredient = p.getIngredientId() == null ? null : ingredientsById.get(p.getIngredientId());
        return new ProductMatchView(p.getId(), p.getStore().getCode(), p.getExternalId(), p.getNameOriginal(),
                p.getNameEn(), p.getBrand(), p.getCategory(), p.getUrl(), p.getPackQty(),
                p.getPackUnit() == null ? null : p.getPackUnit().name(),
                p.getRegularPrice(), p.getPromoPrice(), p.getPromoLabel(), p.getPromoUntil(),
                p.effectivePrice(LocalDate.now()),
                ingredient == null ? null : ingredient.code(), ingredient == null ? null : ingredient.name(),
                p.getMatchConfidence(), p.getMatchStatus());
    }
}
