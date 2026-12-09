package com.apgift.personalization.api;

import com.apgift.common.exception.ApiException;
import com.apgift.personalization.cart.CartCheckoutSupport;
import java.util.Collection;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public Java API of Module 3 for Member 4 (checkout). Use this instead of the cart tables.
 *
 * <ol>
 *   <li>{@link #draftFor(long)} when the signed-in customer opens checkout.</li>
 *   <li>Member 4 validates delivery, payment method and stock, creates its order(s) and reserves stock.</li>
 *   <li>{@link #removeCheckedOutItems} inside the same transaction, after the orders are saved. If the order
 *       transaction rolls back, the cart items stay.</li>
 * </ol>
 */
@Service
public class CartCheckoutService {

    private final CartCheckoutSupport support;

    public CartCheckoutService(CartCheckoutSupport support) {
        this.support = support;
    }

    /** The customer's cart as a checkout draft (empty draft when the customer has no cart). Read-only. */
    @Transactional(readOnly = true)
    public CheckoutDraft draftFor(long customerUserId) {
        return support.draft(customerUserId);
    }

    /**
     * Removes the submitted cart items after a successful checkout. Must run inside Member 4's order transaction
     * (Propagation.MANDATORY), so a failed order never empties the cart.
     *
     * @param expectedRevision the {@code cartRevision} of the draft the customer confirmed
     * @param cartItemIds      top-level item ids from {@code standardItems[].itemId} and
     *                         {@code customRequests[].itemId}
     * @throws ApiException 409 CART_CHANGED when the cart changed since the draft; 422 CART_ITEM_NOT_FOUND when an
     *                      id is not a checkout-ready item of this customer's cart
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int removeCheckedOutItems(long customerUserId, long expectedRevision, Collection<Long> cartItemIds) {
        if (cartItemIds == null || cartItemIds.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "NO_ITEMS", "No cart items were submitted.");
        }
        return support.removeCheckedOut(customerUserId, expectedRevision, cartItemIds);
    }
}
