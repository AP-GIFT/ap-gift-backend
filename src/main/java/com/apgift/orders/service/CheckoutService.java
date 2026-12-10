package com.apgift.orders.service;

import com.apgift.accounts.address.CustomerAddressLookup;
import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.api.DeliveryContracts.DeliveryCheck;
import com.apgift.delivery.api.DeliveryContracts.DeliveryQuote;
import com.apgift.delivery.api.DeliveryValidationService;
import com.apgift.finance.api.PaymentContracts.ObligationRequest;
import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.api.PaymentMethodValidator;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.inventory.api.InventoryReservationService;
import com.apgift.inventory.api.InventoryReservationService.ReservationResult;
import com.apgift.inventory.api.InventoryReservationService.StockLine;
import com.apgift.orders.order.ActorType;
import com.apgift.orders.order.CheckoutRequestRecord;
import com.apgift.orders.order.CheckoutRequestRepository;
import com.apgift.orders.order.CustomerOrder;
import com.apgift.orders.order.CustomerOrder.AddressSnapshot;
import com.apgift.orders.order.CustomerOrder.Contact;
import com.apgift.orders.order.CustomerOrder.DeliverySnapshot;
import com.apgift.orders.order.CustomerOrder.Recipient;
import com.apgift.orders.order.OrderItem;
import com.apgift.orders.order.OrderItemComponent;
import com.apgift.orders.order.OrderItemCustomization;
import com.apgift.orders.order.OrderItemType;
import com.apgift.orders.order.OrderRepository;
import com.apgift.orders.order.OrderStatus;
import com.apgift.orders.order.OrderStatusHistory;
import com.apgift.orders.order.OrderStatusHistoryRepository;
import com.apgift.orders.order.OrderType;
import com.apgift.orders.web.OrderDtos.CheckoutRequest;
import com.apgift.orders.web.OrderDtos.CheckoutResult;
import com.apgift.personalization.api.CartCheckoutService;
import com.apgift.personalization.api.CheckoutDraft;
import com.apgift.personalization.cart.CartDtos.CustomRequestView;
import com.apgift.personalization.cart.CartDtos.CustomizationValue;
import com.apgift.personalization.cart.CartDtos.FileRef;
import com.apgift.personalization.cart.CartDtos.GiftBoxView;
import com.apgift.personalization.cart.CartDtos.Issue;
import com.apgift.personalization.cart.CartDtos.ProductLine;
import com.apgift.personalization.cart.CartDtos.SpecialRequestView;
import com.apgift.personalization.design.DesignApprovalService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Authenticated checkout (Module 4). One transaction: idempotency claim, cart draft (Module 3), price and availability
 * checks (Module 2), delivery area and date (Module 8), payment method (Module 7), standard order confirmation with
 * stock reservation (Module 6) and payment obligation (Module 7), custom request submission (no stock, no obligation),
 * design approval opening (Module 3) and finally removal of the submitted cart items. Any failure rolls everything
 * back, so the cart keeps its items.
 */
@Service
public class CheckoutService {

    private final CheckoutRequestRepository checkoutRequests;
    private final OrderRepository orders;
    private final OrderStatusHistoryRepository history;
    private final OrderReferences references;
    private final OrderViewAssembler views;
    private final CartCheckoutService cart;
    private final CatalogLookupService catalog;
    private final CustomerAddressLookup addresses;
    private final DeliveryValidationService delivery;
    private final PaymentMethodValidator paymentMethods;
    private final PaymentObligationService obligations;
    private final InventoryReservationService inventory;
    private final DesignApprovalService designs;
    private final BusinessTime time;

    public CheckoutService(CheckoutRequestRepository checkoutRequests, OrderRepository orders,
            OrderStatusHistoryRepository history, OrderReferences references, OrderViewAssembler views,
            CartCheckoutService cart, CatalogLookupService catalog, CustomerAddressLookup addresses,
            DeliveryValidationService delivery, PaymentMethodValidator paymentMethods,
            PaymentObligationService obligations, InventoryReservationService inventory,
            DesignApprovalService designs, BusinessTime time) {
        this.checkoutRequests = checkoutRequests;
        this.orders = orders;
        this.history = history;
        this.references = references;
        this.views = views;
        this.cart = cart;
        this.catalog = catalog;
        this.addresses = addresses;
        this.delivery = delivery;
        this.paymentMethods = paymentMethods;
        this.obligations = obligations;
        this.inventory = inventory;
        this.designs = designs;
        this.time = time;
    }

    @Transactional
    public CheckoutResult checkout(long customerId, String idempotencyKey, CheckoutRequest request) {
        String key = requireKey(idempotencyKey);
        String hash = hash(request);
        Instant now = time.now();

        // 1. Idempotency: the first request with this key wins; repeats return the same orders.
        UUID checkoutId = UUID.randomUUID();
        if (checkoutRequests.claim(customerId, key, hash, checkoutId, now) == 0) {
            CheckoutRequestRecord existing = checkoutRequests.findByCustomerIdAndIdempotencyKey(customerId, key)
                    .orElseThrow(() -> new ConflictException("CHECKOUT_IN_PROGRESS",
                            "This checkout is already being processed."));
            if (!existing.getRequestHash().equals(hash)) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This checkout key was already used for a different request.");
            }
            return replay(existing);
        }
        CheckoutRequestRecord record = checkoutRequests.findByCustomerIdAndIdempotencyKey(customerId, key)
                .orElseThrow();

        // 2. Cart draft from Module 3 (live prices and availability)
        CheckoutDraft draft = cart.draftFor(customerId);
        if (draft.standardItems().isEmpty() && draft.customRequests().isEmpty()) {
            throw new BusinessRuleException("CART_EMPTY", "Your cart is empty.");
        }
        if (draft.cartRevision() != request.cartRevision()) {
            throw new ConflictException("CART_CHANGED",
                    "Your cart changed since you reviewed it. Please review your order again.");
        }
        if (!draft.readyForCheckout()) {
            String reasons = draft.blockingIssues().stream().map(Issue::message).distinct()
                    .collect(Collectors.joining(" "));
            throw new BusinessRuleException("CHECKOUT_NOT_READY",
                    reasons.isBlank() ? "Some cart items need attention before checkout." : reasons);
        }

        // 3. Payment method (Module 7) and the details the customer entered
        PaymentMethod method = paymentMethods.requireAvailable(request.paymentMethod());
        Contact contact = new Contact(request.customer().fullName().trim(), request.customer().phone().trim(),
                blankToNull(request.customer().email()));
        Recipient recipient = recipient(request, contact);
        AddressSnapshot address = address(customerId, request);

        // 4. Standard items: current sellable price snapshot (Module 2)
        List<StandardLine> standardLines = standardLines(draft.standardItems());
        BigDecimal standardSubtotal = standardLines.stream().map(StandardLine::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        if (!standardLines.isEmpty() && request.expectedStandardSubtotal() != null
                && request.expectedStandardSubtotal().compareTo(standardSubtotal) != 0) {
            throw new ConflictException("PRICE_CHANGED",
                    "Prices changed since you reviewed your order. The new total is LKR " + standardSubtotal + ".");
        }

        CustomerOrder standard = null;
        CustomerOrder custom = null;
        List<Long> cartItemIds = new ArrayList<>();

        // 5. Standard order: validate delivery, confirm, reserve stock, create payment obligation
        if (!standardLines.isEmpty()) {
            List<Long> variantIds = standardLines.stream().map(l -> l.variant().variantId()).distinct().toList();
            DeliveryQuote quote = validateDelivery(request, address, variantIds, List.of(), false);
            standard = new CustomerOrder(references.next(), checkoutId, OrderType.STANDARD, OrderStatus.CONFIRMED,
                    customerId, contact, recipient, address, snapshot(quote, request), method.name(), now);
            int line = 1;
            for (StandardLine l : standardLines) {
                VariantSnapshot v = l.variant();
                OrderItem item = new OrderItem(line, OrderReferences.itemReference(standard.getReference(), line),
                        OrderItemType.PRODUCT, l.cartLine().itemId(), v.productName(), l.cartLine().quantity(),
                        l.unitPrice(), l.lineTotal())
                        .product(v.productId(), v.variantId(), v.sku(), v.productName(), v.variantLabel(), v.size(),
                                v.color(), v.categoryName(), v.imageUrl(), v.pricingMode().name());
                standard.addItem(item);
                cartItemIds.add(l.cartLine().itemId());
                line++;
            }
            BigDecimal deliveryCharge = quote.deliveryCharge() == null ? BigDecimal.ZERO : quote.deliveryCharge();
            standard.setTotals(standardSubtotal, standardSubtotal, standardSubtotal.add(deliveryCharge).setScale(2));
            standard.confirm(now, quote.date(), standard.getTotal(), null);
            orders.saveAndFlush(standard);
            history.save(new OrderStatusHistory(standard.getId(), null, OrderStatus.CONFIRMED,
                    "Order placed (" + method.displayName() + ") and confirmed automatically after price, stock "
                            + "and delivery checks.", true, ActorType.SYSTEM, customerId, now));

            ReservationResult reserved = inventory.reserve(OrderViewAssembler.STOCK_REFERENCE_TYPE,
                    standard.getReference(), standardLines.stream()
                            .map(l -> new StockLine(l.variant().variantId(), l.cartLine().quantity())).toList());
            int trackedUnits = reserved.lines().stream().filter(r -> r.tracked()).mapToInt(r -> r.quantity()).sum();
            standard.markStockReserved(trackedUnits > 0);
            if (trackedUnits > 0) {
                history.save(new OrderStatusHistory(standard.getId(), OrderStatus.CONFIRMED, OrderStatus.CONFIRMED,
                        trackedUnits + " unit(s) reserved from available stock.", false, ActorType.SYSTEM, null,
                        now));
            }
            obligations.createForConfirmedOrder(new ObligationRequest(standard.getId(), standard.getReference(),
                    customerId, com.apgift.finance.api.OrderType.STANDARD, method, standard.getTotal(), false,
                    "order:" + standard.getId() + ":confirm"));
        }

        // 6. Custom request: snapshot only (no stock, no payment obligation until quotation acceptance)
        if (!draft.customRequests().isEmpty()) {
            List<Long> variantIds = new ArrayList<>();
            for (CustomRequestView r : draft.customRequests()) {
                variantIds.addAll(variantIdsOf(r));
            }
            DeliveryQuote quote = validateDelivery(request, address, variantIds.stream().distinct().toList(),
                    List.of(), true);
            custom = new CustomerOrder(references.next(), checkoutId, OrderType.CUSTOM, OrderStatus.SUBMITTED,
                    customerId, contact, recipient, address, snapshot(quote, request), method.name(), now);
            int line = 1;
            for (CustomRequestView r : draft.customRequests()) {
                custom.addItem(customItem(custom.getReference(), line++, r));
                cartItemIds.add(r.itemId());
            }
            custom.setTotals(null, draft.summary().customKnownSubtotal(), null);
            orders.saveAndFlush(custom);
            history.save(new OrderStatusHistory(custom.getId(), null, OrderStatus.SUBMITTED,
                    "Custom request submitted. AP Gift will review it and send a quotation for your approval.",
                    true, ActorType.CUSTOMER, customerId, now));
            for (OrderItem item : custom.getItems()) {
                if (item.isDesignRequired()) {
                    designs.open(DesignApprovalService.SUBJECT_ORDER_ITEM, item.getItemReference(), customerId,
                            item.getTitle(), instructionsOf(item));
                }
            }
        }

        // 7. Only now remove the submitted cart items (rolls back with this transaction)
        cart.removeCheckedOutItems(customerId, request.cartRevision(), cartItemIds);
        record.complete(standard == null ? null : standard.getReference(),
                custom == null ? null : custom.getReference());
        checkoutRequests.save(record);
        return new CheckoutResult(checkoutId, false, standard == null ? null : views.customerView(standard),
                custom == null ? null : views.customerView(custom));
    }

    private CheckoutResult replay(CheckoutRequestRecord existing) {
        CustomerOrder standard = existing.getStandardReference() == null ? null
                : orders.findByReference(existing.getStandardReference()).orElseThrow();
        CustomerOrder custom = existing.getCustomReference() == null ? null
                : orders.findByReference(existing.getCustomReference()).orElseThrow();
        return new CheckoutResult(existing.getCheckoutId(), true,
                standard == null ? null : views.customerView(standard),
                custom == null ? null : views.customerView(custom));
    }

    // ------------------------------------------------------------------ validation helpers

    private record StandardLine(ProductLine cartLine, VariantSnapshot variant, BigDecimal unitPrice,
            BigDecimal lineTotal) {
    }

    private List<StandardLine> standardLines(List<ProductLine> lines) {
        List<StandardLine> result = new ArrayList<>();
        for (ProductLine line : lines) {
            if (line.quantity() <= 0) {
                throw new BusinessRuleException("INVALID_QUANTITY", "Quantity must be greater than zero.");
            }
            VariantSnapshot v = catalog.requireSellableVariant(line.variantId());
            if (v.unitPrice() == null) {
                throw new BusinessRuleException("PRICE_UNAVAILABLE",
                        v.productName() + " needs a quotation and cannot be ordered as a ready-to-order gift.");
            }
            if (line.unitPrice() != null && line.unitPrice().compareTo(v.unitPrice()) != 0) {
                throw new ConflictException("PRICE_CHANGED",
                        "The price of " + v.productName() + " changed. Please review your order again.");
            }
            BigDecimal unit = v.unitPrice().setScale(2);
            result.add(new StandardLine(line, v, unit, unit.multiply(BigDecimal.valueOf(line.quantity())).setScale(2)));
        }
        return result;
    }

    private Recipient recipient(CheckoutRequest request, Contact contact) {
        var r = request.recipient();
        String message = blankToNull(r.giftMessage());
        if (r.sameAsCustomer()) {
            return new Recipient(true, contact.name(), contact.phone(), message);
        }
        if (r.name() == null || r.name().isBlank() || r.phone() == null || r.phone().isBlank()) {
            throw new BusinessRuleException("RECIPIENT_REQUIRED", "Enter the gift recipient's name and phone number.");
        }
        return new Recipient(false, r.name().trim(), r.phone().trim(), message);
    }

    private AddressSnapshot address(long customerId, CheckoutRequest request) {
        var d = request.delivery();
        String instructions = blankToNull(d.instructions());
        if (d.savedAddressId() != null) {
            CustomerAddressLookup.AddressSnapshot saved = addresses.findOwnedAddress(customerId, d.savedAddressId())
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ADDRESS_NOT_FOUND",
                            "The selected address was not found."));
            return new AddressSnapshot(saved.addressId(), saved.addressLine1(), saved.addressLine2(), saved.city(),
                    saved.district(), saved.postalCode(), instructions != null ? instructions : saved.deliveryNotes());
        }
        if (d.address() == null) {
            throw new BusinessRuleException("ADDRESS_REQUIRED", "Select a saved address or enter a delivery address.");
        }
        var a = d.address();
        return new AddressSnapshot(null, a.addressLine1().trim(), blankToNull(a.addressLine2()), a.city().trim(),
                a.district().trim(), blankToNull(a.postalCode()), instructions);
    }

    /**
     * The delivery area always comes from the delivery address (new or saved): a town-specific area for the address
     * town first, then a district-wide area. The area id the client sends is only a consistency check, so a customer
     * can never combine one address with another area's charge or rules.
     */
    private DeliveryQuote validateDelivery(CheckoutRequest request, AddressSnapshot address, List<Long> variantIds,
            List<Long> productIds, boolean requestOnly) {
        DeliveryCheck check = new DeliveryCheck(null, address.district(), address.city(), request.delivery().date(),
                variantIds, productIds, 0);
        DeliveryQuote quote = delivery.validateRequestedDate(check);
        Long requestedAreaId = request.delivery().areaId();
        if (quote.area() == null || !sameText(quote.area().district(), address.district())
                || (requestedAreaId != null && !requestedAreaId.equals(quote.area().id()))) {
            throw new BusinessRuleException("DELIVERY_AREA_ADDRESS_MISMATCH",
                    "The delivery area does not match the delivery address. Review the delivery charge and date "
                            + "for this address, then try again.");
        }
        if (!requestOnly) {
            // a standard order's date is confirmed at checkout: the owner-side rules must hold too
            delivery.validateConfirmedDate(check);
        }
        return quote;
    }

    private static DeliverySnapshot snapshot(DeliveryQuote quote, CheckoutRequest request) {
        return new DeliverySnapshot(quote.area() == null ? null : quote.area().id(),
                quote.area() == null ? null : quote.area().name(), quote.deliveryCharge(),
                request.delivery().date());
    }

    // ------------------------------------------------------------------ custom request snapshots

    private static List<Long> variantIdsOf(CustomRequestView r) {
        List<Long> ids = new ArrayList<>();
        if (r.product() != null && r.product().variantId() != null) {
            ids.add(r.product().variantId());
        }
        if (r.giftBox() != null) {
            r.giftBox().items().stream().map(ProductLine::variantId).filter(Objects::nonNull).forEach(ids::add);
        }
        return ids;
    }

    private OrderItem customItem(String orderReference, int line, CustomRequestView r) {
        String itemRef = OrderReferences.itemReference(orderReference, line);
        OrderItemType type = OrderItemType.valueOf(r.type());
        String pending = r.pendingCharges() == null ? null : String.join("\n", r.pendingCharges());
        switch (type) {
            case CUSTOMIZED_PRODUCT, QUOTATION_PRODUCT -> {
                ProductLine p = r.product();
                VariantSnapshot v = catalog.findVariant(p.variantId()).orElse(null);
                String category = v == null ? null : v.categoryName();
                boolean design = type == OrderItemType.CUSTOMIZED_PRODUCT && needsDesignApproval(category, p);
                OrderItem item = new OrderItem(line, itemRef, type, r.itemId(), p.productName(), p.quantity(),
                        p.unitPrice(), p.lineTotal())
                        .product(p.productId(), p.variantId(), p.sku(), p.productName(), p.variantLabel(), p.size(),
                                p.color(), category, p.imageUrl(), p.pricingMode())
                        .notes(pending, null, design);
                addCustomization(item, p.customization());
                return item;
            }
            case GIFT_BOX -> {
                GiftBoxView box = r.giftBox();
                OrderItem item = new OrderItem(line, itemRef, type, r.itemId(), r.title(), 1, null,
                        r.knownSubtotal()).notes(pending, null, false);
                String image = box.items().stream().map(ProductLine::imageUrl).filter(Objects::nonNull).findFirst()
                        .orElse(null);
                item.product(null, null, null, null, null, null, null, null, image, null);
                for (ProductLine p : box.items()) {
                    item.addComponent(new OrderItemComponent("PRODUCT", p.productId(), p.variantId(), p.sku(),
                            p.productName(), p.variantLabel(), p.quantity(), p.unitPrice(), p.lineTotal(), null));
                }
                for (SpecialRequestView s : box.specialItems()) {
                    item.addComponent(new OrderItemComponent("SPECIAL_ITEM", null, null, null, s.itemName(), null,
                            s.quantity(), null, null, specialDetails(s)));
                }
                var pz = box.personalization();
                if (pz != null) {
                    addValue(item, "occasion", "Occasion", pz.occasion());
                    addValue(item, "relationship", "Relationship", pz.relationship());
                    addValue(item, "recipientName", "Recipient name", pz.recipientName());
                    addValue(item, "boxStyle", "Box style", pz.boxStyle());
                    addValue(item, "boxColour", "Box colour", pz.boxColour());
                    addValue(item, "wrappingStyle", "Wrapping style", pz.wrappingStyle());
                    addValue(item, "giftMessage", "Gift message", pz.giftMessage());
                    addValue(item, "instructions", "Instructions", pz.instructions());
                    addFile(item, "referenceImage", "Reference image", pz.referenceImage());
                }
                return item;
            }
            case SPECIAL_REQUEST -> {
                SpecialRequestView s = r.specialRequest();
                OrderItem item = new OrderItem(line, itemRef, type, r.itemId(), s.itemName(), s.quantity(), null,
                        null).notes(pending, specialDetails(s), false);
                item.product(null, null, null, null, null, null, null, s.categoryName(), null, null);
                addFile(item, "referenceImage", "Reference image", s.referenceImage());
                return item;
            }
            default -> throw new BusinessRuleException("CHECKOUT_NOT_READY", "Unsupported cart item.");
        }
    }

    /**
     * Design approval (Module 3) is required for personalized products that are printed from the customer's artwork:
     * mugs, or any personalized product with an image upload. Recorded in DECISIONS.md.
     */
    static boolean needsDesignApproval(String categoryName, ProductLine p) {
        boolean mug = categoryName != null && categoryName.toLowerCase(Locale.ROOT).contains("mug")
                || p.productName() != null && p.productName().toLowerCase(Locale.ROOT).contains("mug");
        boolean image = p.customization() != null && p.customization().stream()
                .anyMatch(c -> "IMAGE_UPLOAD".equals(c.type()) && (c.file() != null || c.value() != null));
        return mug || image;
    }

    private static void addCustomization(OrderItem item, List<CustomizationValue> values) {
        if (values == null) {
            return;
        }
        for (CustomizationValue c : values) {
            FileRef f = c.file();
            item.addCustomization(new OrderItemCustomization(c.key(), c.label(), c.type(),
                    f == null ? truncate(c.value(), 2000) : null, f == null ? null : f.id(),
                    f == null ? null : f.fileName()));
        }
    }

    private static void addValue(OrderItem item, String key, String label, String value) {
        if (value != null && !value.isBlank()) {
            item.addCustomization(new OrderItemCustomization(key, label, "TEXT", truncate(value, 2000), null, null));
        }
    }

    private static void addFile(OrderItem item, String key, String label, FileRef file) {
        if (file != null) {
            item.addCustomization(new OrderItemCustomization(key, label, "IMAGE_UPLOAD", null, file.id(),
                    file.fileName()));
        }
    }

    private static String specialDetails(SpecialRequestView s) {
        List<String> parts = new ArrayList<>();
        parts.add(s.description());
        if (s.preferences() != null && !s.preferences().isBlank()) {
            parts.add("Preferences: " + s.preferences());
        }
        if (s.budget() != null) {
            parts.add("Budget: LKR " + s.budget().toPlainString());
        }
        if (s.notes() != null && !s.notes().isBlank()) {
            parts.add("Notes: " + s.notes());
        }
        return truncate(String.join("\n", parts), 2000);
    }

    private static String instructionsOf(OrderItem item) {
        return item.getCustomizations().stream().filter(c -> c.getValue() != null)
                .map(c -> c.getLabel() + ": " + c.getValue()).collect(Collectors.joining("\n"));
    }

    // ------------------------------------------------------------------ small helpers

    private static String requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED",
                    "An Idempotency-Key header is required for checkout.");
        }
        String trimmed = key.trim();
        if (trimmed.length() < 8 || trimmed.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_INVALID",
                    "The Idempotency-Key must be 8 to 100 characters.");
        }
        return trimmed;
    }

    static String hash(CheckoutRequest request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(request.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean sameText(String a, String b) {
        return a != null && b != null && a.trim().equalsIgnoreCase(b.trim());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

}
