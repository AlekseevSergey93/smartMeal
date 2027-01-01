package org.smart.meal.optimization.web;

import org.smart.meal.i18n.AppLocale;
import org.smart.meal.optimization.CartOptionService;
import org.smart.meal.optimization.CartOptionsResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Locale;
import java.util.UUID;

/**
 * Where to buy a shopping list of the authenticated user: store-limit comparisons with products and links.
 * Calculated on every request from the current prices and the included positions. Names follow
 * {@code Accept-Language}.
 */
@RestController
class CartOptionController {

    private final CartOptionService cartOptions;

    CartOptionController(CartOptionService cartOptions) {
        this.cartOptions = cartOptions;
    }

    record ProductChoice(UUID productId) {}

    /** A null productId restores automatic selection. All prices come from the server. */
    @PutMapping("/api/v1/shopping-lists/{listId}/items/{itemId}/product")
    CartOptionsResponse choose(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID listId, @PathVariable UUID itemId,
                               @RequestBody ProductChoice choice, Locale locale) {
        return cartOptions.choose(CurrentUser.id(jwt), listId, itemId, choice.productId(), AppLocale.from(locale));
    }

    @GetMapping("/api/v1/shopping-lists/{listId}/cart-options")
    ResponseEntity<CartOptionsResponse> options(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID listId,
                                                Locale locale) {
        return ResponseEntity.ok().header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE)
                .body(cartOptions.options(CurrentUser.id(jwt), listId, AppLocale.from(locale)));
    }
}
