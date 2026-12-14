package org.smart.meal.shopping.web;

import jakarta.validation.Valid;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.shopping.ShoppingListResponse;
import org.smart.meal.shopping.ShoppingListService;
import org.smart.meal.shopping.ShoppingListSummary;
import org.smart.meal.shopping.UpdateShoppingItemRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Shopping lists of the authenticated user, one per confirmed meal plan. The list is built
 * asynchronously after the plan is confirmed, so right after confirmation it may not exist yet.
 * Ingredient names follow {@code Accept-Language}.
 */
@RestController
@RequestMapping("/api/v1/shopping-lists")
class ShoppingListController {

    private final ShoppingListService shoppingLists;

    ShoppingListController(ShoppingListService shoppingLists) {
        this.shoppingLists = shoppingLists;
    }

    @GetMapping
    List<ShoppingListSummary> list(@AuthenticationPrincipal Jwt jwt,
                                   @RequestParam(required = false) UUID mealPlanId) {
        return shoppingLists.list(CurrentUser.id(jwt), mealPlanId);
    }

    @GetMapping("/{listId}")
    ResponseEntity<ShoppingListResponse> get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID listId,
                                             Locale locale) {
        return localized(shoppingLists.get(CurrentUser.id(jwt), listId, AppLocale.from(locale)));
    }

    /** Includes the position in the purchase or excludes it; returns the whole list. */
    @PatchMapping("/{listId}/items/{itemId}")
    ResponseEntity<ShoppingListResponse> updateItem(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID listId,
                                                    @PathVariable UUID itemId,
                                                    @Valid @RequestBody UpdateShoppingItemRequest request,
                                                    Locale locale) {
        return localized(shoppingLists.setInclude(CurrentUser.id(jwt), listId, itemId, request.include(),
                AppLocale.from(locale)));
    }

    private static <T> ResponseEntity<T> localized(T body) {
        return ResponseEntity.ok().header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE).body(body);
    }
}
