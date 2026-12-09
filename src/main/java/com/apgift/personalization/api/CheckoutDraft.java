package com.apgift.personalization.api;

import com.apgift.personalization.cart.CartDtos.CartSummary;
import com.apgift.personalization.cart.CartDtos.CustomRequestView;
import com.apgift.personalization.cart.CartDtos.Issue;
import com.apgift.personalization.cart.CartDtos.ProductLine;
import java.util.List;
import java.util.UUID;

/**
 * Checkout draft contract for Member 4 (orders). Built from the customer's cart with live catalog prices and live
 * availability; nothing is reserved and nothing is created.
 *
 * <ul>
 *   <li>{@code standardItems}: fixed-price, not personalized lines. Member 4 validates and confirms them as a
 *       standard order (copying unitPrice into the order snapshot and reserving stock through Module 6).</li>
 *   <li>{@code customRequests}: personalized or quotation-required products, gift boxes (components, special items
 *       and personalization) and special sourcing requests. They become the custom request reference that
 *       Module 5 quotes; knownSubtotal holds only known item prices and pendingCharges what is still unpriced.</li>
 *   <li>{@code cartRevision}: pass it back to {@link CartCheckoutService#removeCheckedOutItems} so items that
 *       changed after the draft was shown are never removed silently.</li>
 *   <li>File references ({@code FileRef.id}) are PRIVATE stored files; the owner can read them through
 *       {@code /api/v1/files/{id}}. Member 4 should copy the ids into the order snapshot.</li>
 * </ul>
 *
 * @param readyForCheckout at least one item and no blocking issues
 */
public record CheckoutDraft(UUID cartId, long customerUserId, long cartRevision, List<ProductLine> standardItems,
        List<CustomRequestView> customRequests, CartSummary summary, List<Issue> blockingIssues,
        boolean readyForCheckout) {
}
