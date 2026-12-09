package com.apgift.personalization.cart;

import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.personalization.api.CheckoutDraft;
import com.apgift.personalization.cart.CartDtos.CartView;
import com.apgift.personalization.cart.CartDtos.Issue;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Implementation behind {@link com.apgift.personalization.api.CartCheckoutService}. */
@Component
public class CartCheckoutSupport {

    private final CartRepository carts;
    private final CartViewBuilder views;
    private final Clock clock;

    CartCheckoutSupport(CartRepository carts, CartViewBuilder views, Clock clock) {
        this.carts = carts;
        this.views = views;
        this.clock = clock;
    }

    public CheckoutDraft draft(long customerUserId) {
        return carts.findActiveForCustomer(customerUserId).map(cart -> toDraft(customerUserId, cart))
                .orElseGet(() -> new CheckoutDraft(null, customerUserId, 0, List.of(), List.of(),
                        emptySummary(), List.of(), false));
    }

    CheckoutDraft toDraft(long customerUserId, Cart cart) {
        CartView view = views.cartView(cart, List.of());
        List<Issue> blocking = Stream.concat(view.standardItems().stream().flatMap(l -> l.issues().stream()),
                view.customRequests().stream().flatMap(c -> c.issues().stream())).filter(Issue::blocking).toList();
        return new CheckoutDraft(cart.getPublicId(), customerUserId, cart.getRevision(), view.standardItems(),
                view.customRequests(), view.summary(), blocking, view.summary().checkoutReady());
    }

    public int removeCheckedOut(long customerUserId, long expectedRevision, Collection<Long> itemIds) {
        Cart cart = carts.lockActiveForCustomer(customerUserId).orElseThrow(
                () -> new BusinessRuleException("CART_ITEM_NOT_FOUND", "The cart items were not found."));
        if (cart.getRevision() != expectedRevision) {
            throw new ApiException(HttpStatus.CONFLICT, "CART_CHANGED",
                    "Your cart changed. Please review it again before placing the order.");
        }
        Set<Long> wanted = new HashSet<>(itemIds);
        List<CartItem> matched = cart.activeItems().stream().filter(i -> wanted.contains(i.getId())).toList();
        if (matched.size() != wanted.size()) {
            throw new BusinessRuleException("CART_ITEM_NOT_FOUND", "Some submitted cart items were not found.");
        }
        cart.getItems().removeAll(matched);
        cart.touch(Instant.now(clock));
        return matched.size();
    }

    private static CartDtos.CartSummary emptySummary() {
        var zero = com.apgift.common.util.Money.of(java.math.BigDecimal.ZERO);
        return new CartDtos.CartSummary(0, zero, zero, 0, zero, false, List.of(), "CALCULATED_AT_CHECKOUT", 0, false,
                com.apgift.common.util.Money.CURRENCY);
    }
}
