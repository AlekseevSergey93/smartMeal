package org.smart.meal.pricing.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.smart.meal.catalog.PageResponse;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.pricing.MatchDecisionRequest;
import org.smart.meal.pricing.MatchStatus;
import org.smart.meal.pricing.PricingAdminService;
import org.smart.meal.pricing.ProductMatchModerationService;
import org.smart.meal.pricing.ProductMatchView;
import org.smart.meal.pricing.ProductRematchResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.UUID;

/**
 * Moderation of product ↔ ingredient matches (back end of the admin page). The application has a single
 * user and no roles yet, so any authenticated user is the administrator.
 */
@Validated
@RestController
@RequestMapping("/api/v1/admin/pricing/matches")
class ProductMatchController {

    private final ProductMatchModerationService moderation;
    private final PricingAdminService admin;

    ProductMatchController(ProductMatchModerationService moderation, PricingAdminService admin) {
        this.moderation = moderation;
        this.admin = admin;
    }

    @GetMapping
    ResponseEntity<PageResponse<ProductMatchView>> list(
            @RequestParam(defaultValue = "PENDING") MatchStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size,
            Locale locale) {
        return localized(moderation.list(status, AppLocale.from(locale), page, size));
    }

    /** Confirms the match (with the suggested or another ingredient) or rejects it. */
    @PutMapping("/{productId}")
    ResponseEntity<ProductMatchView> decide(@PathVariable UUID productId,
                                            @Valid @RequestBody MatchDecisionRequest request, Locale locale) {
        return localized(moderation.decide(productId, request, AppLocale.from(locale)));
    }

    /**
     * Matches the automatic decisions again after the ingredient dictionary changed, then recalculates
     * availability and portion costs. Synchronous.
     */
    @PostMapping("/rematch")
    ProductRematchResponse rematch() {
        return admin.rematchProducts();
    }

    private static <T> ResponseEntity<T> localized(T body) {
        return ResponseEntity.ok().header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE).body(body);
    }
}
