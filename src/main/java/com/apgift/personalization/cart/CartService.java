package com.apgift.personalization.cart;

import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.CategorySnapshot;
import com.apgift.catalog.api.CatalogLookupService.ProductSnapshot;
import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.integration.StockAvailabilityProvider;
import com.apgift.catalog.integration.StockStatus;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.catalog.product.PricingMode;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.files.FileStorageService.FileContent;
import com.apgift.common.ratelimit.RateLimiter;
import com.apgift.common.util.SecureTokens;
import com.apgift.common.web.ClientInfo;
import com.apgift.personalization.cart.CartDtos.AddItemRequest;
import com.apgift.personalization.cart.CartDtos.BoxItemRequest;
import com.apgift.personalization.cart.CartDtos.BoxPersonalizationRequest;
import com.apgift.personalization.cart.CartDtos.CartView;
import com.apgift.personalization.cart.CartDtos.FileRef;
import com.apgift.personalization.cart.CartDtos.GiftBoxOptions;
import com.apgift.personalization.cart.CartDtos.GiftBoxView;
import com.apgift.personalization.cart.CartDtos.Issue;
import com.apgift.personalization.cart.CartDtos.Notice;
import com.apgift.personalization.cart.CartDtos.SpecialRequestRequest;
import com.apgift.personalization.cart.CartDtos.UpdateItemRequest;
import com.apgift.personalization.config.PersonalizationProperties;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Guest and customer carts: identification, merging after sign-in, product lines, gift boxes, special requests and
 * reference images. Every change locks the cart row, re-validates against the live catalog and inventory, and
 * bumps the cart revision. Nothing here reserves stock or creates orders.
 */
@Service
public class CartService {

    private final CartRepository carts;
    private final CartItemRepository items;
    private final CartFileRepository cartFiles;
    private final CartAccess access;
    private final CartFileService files;
    private final CartViewBuilder views;
    private final CustomizationValidator customizations;
    private final CatalogLookupService catalog;
    private final ObjectProvider<StockAvailabilityProvider> stockProvider;
    private final PersonalizationProperties properties;
    private final RateLimiter rateLimiter;
    private final EntityManager entityManager;
    private final Clock clock;

    public CartService(CartRepository carts, CartItemRepository items, CartFileRepository cartFiles,
            CartAccess access, CartFileService files, CartViewBuilder views, CustomizationValidator customizations,
            CatalogLookupService catalog, ObjectProvider<StockAvailabilityProvider> stockProvider,
            PersonalizationProperties properties, RateLimiter rateLimiter, EntityManager entityManager,
            Clock clock) {
        this.carts = carts;
        this.items = items;
        this.cartFiles = cartFiles;
        this.access = access;
        this.files = files;
        this.views = views;
        this.customizations = customizations;
        this.catalog = catalog;
        this.stockProvider = stockProvider;
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /** The resolved cart (null when a guest has none yet) and notices such as a completed merge. */
    public record Resolved(Cart cart, List<Notice> notices) {
    }

    // ------------------------------------------------------------------ identification and merging

    /**
     * Finds the caller's cart. A signed-in customer who still carries a guest cart cookie gets the guest items
     * merged into their own cart and the cookie cleared. With {@code create} a missing cart is created (guests get
     * a new random token cookie).
     */
    @Transactional
    public Resolved resolve(HttpServletRequest request, HttpServletResponse response, boolean create) {
        Long customer = access.customerIdOrNull();
        String token = access.readGuestToken(request);
        Instant now = Instant.now(clock);
        if (customer != null) {
            List<Notice> notices = new ArrayList<>();
            Optional<Cart> guest = token == null ? Optional.empty()
                    : carts.lockActiveGuest(SecureTokens.sha256Hex(token));
            if (token != null) {
                access.clearGuestToken(response);
            }
            if (!create && guest.isEmpty()) {
                return new Resolved(carts.findActiveForCustomer(customer).orElse(null), notices);
            }
            Cart cart = lockCustomerCart(customer, now);
            if (guest.isPresent()) {
                cart = merge(guest.get(), cart, notices, now);
            }
            return new Resolved(cart, notices);
        }
        if (token != null) {
            String hash = SecureTokens.sha256Hex(token);
            Optional<Cart> guest = (create ? carts.lockActiveGuest(hash) : carts.findActiveGuest(hash))
                    .filter(c -> !c.isExpired(now, properties.guestCartTtl()));
            if (guest.isPresent()) {
                if (create) {
                    guest.get().seen(now);
                    access.writeGuestToken(response, token); // sliding expiry
                }
                return new Resolved(guest.get(), List.of());
            }
        }
        if (!create) {
            return new Resolved(null, List.of());
        }
        rateLimiter.consume("guest-cart-create", ClientInfo.from(request).ipAddress(), properties.guestCartsPerHour(),
                Duration.ofHours(1), "TOO_MANY_CARTS", "Too many new carts from this network. Please try later.");
        String newToken = SecureTokens.urlToken(32);
        Cart cart = carts.save(Cart.guest(SecureTokens.sha256Hex(newToken), now));
        access.writeGuestToken(response, newToken);
        return new Resolved(cart, List.of());
    }

    private Cart lockCustomerCart(long customerId, Instant now) {
        carts.insertCustomerCartIfMissing(UUID.randomUUID(), customerId, now);
        return carts.lockActiveForCustomer(customerId).orElseThrow();
    }

    /**
     * Moves a guest cart into the customer's cart: identical standard lines are combined (capped at the maximum
     * line quantity), everything else (personalized items, gift boxes, special requests, images, bulk inquiry
     * drafts) moves as it is. The guest cart is closed and its token can no longer be used.
     */
    private Cart merge(Cart guest, Cart target, List<Notice> notices, Instant now) {
        int moved = 0;
        boolean limited = false;
        for (CartItem item : new ArrayList<>(guest.getItems())) {
            moved++;
            if (!isStandardCandidate(item)) {
                continue;
            }
            Optional<CartItem> same = findStandardLine(target, item.getVariantId(), null);
            if (same.isPresent()) {
                int total = same.get().getQuantity() + item.getQuantity();
                if (total > properties.maxLineQuantity()) {
                    limited = true;
                    total = properties.maxLineQuantity();
                }
                same.get().setQuantity(total);
                same.get().changed(now);
                guest.getItems().remove(item);
            }
        }
        entityManager.flush();
        items.moveTopLevelItems(guest, target);
        cartFiles.moveFiles(guest.getId(), target.getId());
        carts.moveBulkInquiries(guest.getId(), target.getId());
        guest.markMergedInto(target, now);
        target.touch(now);
        entityManager.flush();
        Long customerId = target.getCustomerUserId();
        entityManager.clear();
        Cart reloaded = carts.lockActiveForCustomer(customerId).orElseThrow();
        if (moved > 0) {
            notices.add(new Notice("CART_MERGED", "Items you added before signing in are now in your cart."));
        }
        if (limited) {
            notices.add(new Notice("QUANTITY_LIMITED",
                    "Some quantities were reduced to the maximum of " + properties.maxLineQuantity() + " per item."));
        }
        return reloaded;
    }

    // ------------------------------------------------------------------ cart

    @Transactional
    public CartView view(HttpServletRequest request, HttpServletResponse response) {
        Resolved resolved = resolve(request, response, false);
        return resolved.cart() == null ? empty() : views.cartView(resolved.cart(), resolved.notices());
    }

    @Transactional
    public CartView merge(HttpServletRequest request, HttpServletResponse response) {
        access.assertSameSite(request);
        access.requireCustomer();
        Resolved resolved = resolve(request, response, true);
        return views.cartView(resolved.cart(), resolved.notices());
    }

    @Transactional
    public CartView addItem(HttpServletRequest request, HttpServletResponse response, AddItemRequest body) {
        access.assertSameSite(request);
        Resolved resolved = resolve(request, response, true);
        Cart cart = resolved.cart();
        Instant now = Instant.now(clock);
        VariantSnapshot variant = catalog.requireSellableVariant(body.variantId());
        ProductSnapshot product = requireProduct(variant);
        checkLineQuantity(body.quantity());
        CartItem item = CartItem.product(cart, variant.variantId(), body.quantity(), variant.unitPrice(), now);
        List<CartItemCustomization> values = customizations.validate(cart, item, product.customizationFields(),
                body.customization());
        Optional<CartItem> same = values.isEmpty() && variant.pricingMode() == PricingMode.FIXED_PRICE
                ? findStandardLine(cart, variant.variantId(), null) : Optional.empty();
        if (same.isPresent()) {
            int total = same.get().getQuantity() + body.quantity();
            checkLineQuantity(total);
            checkStock(variant, total);
            same.get().setQuantity(total);
            same.get().refreshAddedPrice(variant.unitPrice());
            same.get().changed(now);
        } else {
            checkStock(variant, body.quantity());
            checkItemCount(cart);
            item.replaceCustomizations(values);
            cart.getItems().add(item);
        }
        cart.touch(now);
        return view(cart, resolved.notices());
    }

    @Transactional
    public CartView updateItem(HttpServletRequest request, HttpServletResponse response, long itemId,
            UpdateItemRequest body) {
        access.assertSameSite(request);
        Resolved resolved = resolve(request, response, true);
        Cart cart = resolved.cart();
        Instant now = Instant.now(clock);
        CartItem item = topLevel(cart, itemId, CartItemType.PRODUCT);
        VariantSnapshot current = catalog.findVariant(item.getVariantId()).orElse(null);
        VariantSnapshot variant = current;
        if (body.variantId() != null && !body.variantId().equals(item.getVariantId())) {
            variant = catalog.requireSellableVariant(body.variantId());
            if (current != null && !variant.productId().equals(current.productId())) {
                throw new BusinessRuleException("VARIANT_NOT_OF_PRODUCT", "Choose an option of the same product.");
            }
            item.changeVariant(variant.variantId(), variant.unitPrice());
        }
        if (variant == null || !variant.sellable()) {
            throw new BusinessRuleException("PRODUCT_NOT_AVAILABLE", "This product is no longer available.");
        }
        if (body.customization() != null) {
            ProductSnapshot product = requireProduct(variant);
            item.replaceCustomizations(customizations.validate(cart, item, product.customizationFields(),
                    body.customization()));
        }
        int quantity = body.quantity() != null ? body.quantity() : item.getQuantity();
        checkLineQuantity(quantity);
        Optional<CartItem> same = !item.isCustomized() && variant.pricingMode() == PricingMode.FIXED_PRICE
                ? findStandardLine(cart, variant.variantId(), item) : Optional.empty();
        if (same.isPresent()) {
            int total = same.get().getQuantity() + quantity;
            checkLineQuantity(total);
            checkStock(variant, total);
            same.get().setQuantity(total);
            same.get().changed(now);
            cart.getItems().remove(item);
        } else {
            checkStock(variant, quantity);
            item.setQuantity(quantity);
            item.changed(now);
        }
        cart.touch(now);
        return view(cart, resolved.notices());
    }

    @Transactional
    public CartView removeItem(HttpServletRequest request, HttpServletResponse response, long itemId) {
        access.assertSameSite(request);
        Resolved resolved = resolve(request, response, true);
        Cart cart = resolved.cart();
        CartItem item = topLevel(cart, itemId, null);
        cart.getItems().remove(item);
        cart.touch(Instant.now(clock));
        return view(cart, resolved.notices());
    }

    // ------------------------------------------------------------------ uploads

    @Transactional
    public FileRef upload(HttpServletRequest request, HttpServletResponse response, MultipartFile file) {
        access.assertSameSite(request);
        rateLimiter.consume("cart-upload", ClientInfo.from(request).ipAddress(), properties.uploadsPerHour(),
                Duration.ofHours(1), "TOO_MANY_UPLOADS", "Too many uploads. Please try again later.");
        Cart cart = resolve(request, response, true).cart();
        return files.upload(cart, file, cart.getCustomerUserId());
    }

    @Transactional
    public FileContent openUpload(HttpServletRequest request, HttpServletResponse response, UUID publicId) {
        return files.open(resolve(request, response, false).cart(), publicId);
    }

    // ------------------------------------------------------------------ gift boxes

    public GiftBoxOptions giftBoxOptions() {
        return new GiftBoxOptions(properties.occasions(), properties.relationships(), properties.boxStyles(),
                properties.boxColours(), properties.wrappingStyles(), properties.maxGiftBoxUnits(),
                properties.maxLineQuantity(), properties.maxGiftBoxSpecialItems(), 250);
    }

    /** The gift box being built (DRAFT), or null. */
    @Transactional
    public GiftBoxView currentBox(HttpServletRequest request, HttpServletResponse response) {
        Cart cart = resolve(request, response, false).cart();
        return cart == null ? null : draftBox(cart).map(views::giftBox).orElse(null);
    }

    @Transactional
    public GiftBoxView startBox(HttpServletRequest request, HttpServletResponse response) {
        access.assertSameSite(request);
        Cart cart = resolve(request, response, true).cart();
        Optional<CartItem> draft = draftBox(cart);
        if (draft.isPresent()) {
            return views.giftBox(draft.get());
        }
        checkItemCount(cart);
        CartItem box = CartItem.giftBox(cart, Instant.now(clock));
        cart.getItems().add(box);
        cart.touch(Instant.now(clock));
        entityManager.flush();
        return views.giftBox(box);
    }

    @Transactional
    public GiftBoxView box(HttpServletRequest request, HttpServletResponse response, long boxId) {
        Cart cart = resolve(request, response, false).cart();
        if (cart == null) {
            throw notFound();
        }
        return views.giftBox(topLevel(cart, boxId, CartItemType.GIFT_BOX));
    }

    @Transactional
    public GiftBoxView addBoxItem(HttpServletRequest request, HttpServletResponse response, long boxId,
            BoxItemRequest body) {
        access.assertSameSite(request);
        Cart cart = resolve(request, response, true).cart();
        CartItem box = topLevel(cart, boxId, CartItemType.GIFT_BOX);
        Instant now = Instant.now(clock);
        VariantSnapshot variant = catalog.requireSellableVariant(body.variantId());
        if (!variant.giftBoxEligible() || variant.pricingMode() != PricingMode.FIXED_PRICE) {
            throw new BusinessRuleException("NOT_GIFT_BOX_ELIGIBLE",
                    "This item cannot be added to a gift box. Ask for it as a special item instead.");
        }
        Optional<CartItem> same = box.getComponents().stream()
                .filter(c -> c.getItemType() == CartItemType.PRODUCT && variant.variantId().equals(c.getVariantId()))
                .findFirst();
        int quantity = body.quantity() + same.map(CartItem::getQuantity).orElse(0);
        checkLineQuantity(quantity);
        checkBoxUnits(box, body.quantity());
        checkStock(variant, quantity);
        if (same.isPresent()) {
            same.get().setQuantity(quantity);
            same.get().refreshAddedPrice(variant.unitPrice());
            same.get().changed(now);
        } else {
            box.getComponents().add(CartItem.boxComponent(box, variant.variantId(), body.quantity(),
                    variant.unitPrice(), now));
        }
        box.changed(now);
        cart.touch(now);
        entityManager.flush();
        return views.giftBox(box);
    }

    @Transactional
    public GiftBoxView updateBoxItem(HttpServletRequest request, HttpServletResponse response, long boxId,
            long componentId, int quantity) {
        access.assertSameSite(request);
        Cart cart = resolve(request, response, true).cart();
        CartItem box = topLevel(cart, boxId, CartItemType.GIFT_BOX);
        CartItem component = component(box, componentId);
        Instant now = Instant.now(clock);
        if (component.getItemType() == CartItemType.PRODUCT) {
            checkLineQuantity(quantity);
            checkBoxUnits(box, quantity - component.getQuantity());
            VariantSnapshot variant = catalog.requireSellableVariant(component.getVariantId());
            checkStock(variant, quantity);
        } else {
            checkLineQuantity(quantity);
        }
        component.setQuantity(quantity);
        component.changed(now);
        cart.touch(now);
        entityManager.flush();
        return views.giftBox(box);
    }

    @Transactional
    public GiftBoxView removeBoxItem(HttpServletRequest request, HttpServletResponse response, long boxId,
            long componentId) {
        access.assertSameSite(request);
        Cart cart = resolve(request, response, true).cart();
        CartItem box = topLevel(cart, boxId, CartItemType.GIFT_BOX);
        box.getComponents().remove(component(box, componentId));
        cart.touch(Instant.now(clock));
        entityManager.flush();
        return views.giftBox(box);
    }

    @Transactional
    public GiftBoxView personalizeBox(HttpServletRequest request, HttpServletResponse response, long boxId,
            BoxPersonalizationRequest body) {
        access.assertSameSite(request);
        Cart cart = resolve(request, response, true).cart();
        CartItem box = topLevel(cart, boxId, CartItemType.GIFT_BOX);
        box.personalizeBox(option(body.occasion(), properties.occasions(), "occasion"),
                option(body.relationship(), properties.relationships(), "relationship"),
                trim(body.recipientName()), option(body.boxStyle(), properties.boxStyles(), "box preference"),
                option(body.boxColour(), properties.boxColours(), "box colour"),
                option(body.wrappingStyle(), properties.wrappingStyles(), "wrapping style"),
                trim(body.giftMessage()), trim(body.instructions()),
                files.requireOwnedFile(cart, body.referenceImageId()));
        Instant now = Instant.now(clock);
        box.changed(now);
        cart.touch(now);
        entityManager.flush();
        return views.giftBox(box);
    }

    /** Moves a finished gift box into the cart as a custom request. */
    @Transactional
    public CartView addBoxToCart(HttpServletRequest request, HttpServletResponse response, long boxId) {
        access.assertSameSite(request);
        Resolved resolved = resolve(request, response, true);
        Cart cart = resolved.cart();
        CartItem box = topLevel(cart, boxId, CartItemType.GIFT_BOX);
        GiftBoxView view = views.giftBox(box);
        Optional<Issue> blocking = view.issues().stream().filter(Issue::blocking).findFirst();
        if (blocking.isPresent()) {
            throw new BusinessRuleException("GIFT_BOX_INCOMPLETE", blocking.get().message());
        }
        box.activate();
        Instant now = Instant.now(clock);
        box.changed(now);
        cart.touch(now);
        return view(cart, resolved.notices());
    }

    // ------------------------------------------------------------------ special requests

    @Transactional
    public CartView addSpecialRequest(HttpServletRequest request, HttpServletResponse response,
            SpecialRequestRequest body) {
        access.assertSameSite(request);
        Resolved resolved = resolve(request, response, true);
        Cart cart = resolved.cart();
        Instant now = Instant.now(clock);
        CartItem box = null;
        if (body.giftBoxId() != null) {
            box = topLevel(cart, body.giftBoxId(), CartItemType.GIFT_BOX);
            long specials = box.getComponents().stream()
                    .filter(c -> c.getItemType() == CartItemType.SPECIAL_REQUEST).count();
            if (specials >= properties.maxGiftBoxSpecialItems()) {
                throw new BusinessRuleException("GIFT_BOX_SPECIAL_LIMIT",
                        "A gift box can hold up to " + properties.maxGiftBoxSpecialItems() + " special items.");
            }
        } else {
            checkItemCount(cart);
        }
        checkLineQuantity(body.quantity());
        CartItem item = CartItem.specialRequest(cart, box, now);
        describe(cart, item, body);
        if (box != null) {
            box.getComponents().add(item);
            box.changed(now);
        } else {
            cart.getItems().add(item);
        }
        cart.touch(now);
        return view(cart, resolved.notices());
    }

    @Transactional
    public CartView updateSpecialRequest(HttpServletRequest request, HttpServletResponse response, long itemId,
            SpecialRequestRequest body) {
        access.assertSameSite(request);
        Resolved resolved = resolve(request, response, true);
        Cart cart = resolved.cart();
        CartItem item = findOwned(cart, itemId).filter(i -> i.getItemType() == CartItemType.SPECIAL_REQUEST)
                .orElseThrow(CartService::notFound);
        checkLineQuantity(body.quantity());
        describe(cart, item, body);
        Instant now = Instant.now(clock);
        item.changed(now);
        cart.touch(now);
        return view(cart, resolved.notices());
    }

    private void describe(Cart cart, CartItem item, SpecialRequestRequest body) {
        CategorySnapshot category = catalog.findCategory(body.categoryId()).filter(CategorySnapshot::active)
                .orElseThrow(() -> new BusinessRuleException("CATEGORY_NOT_FOUND", "Choose a product category."));
        item.describeRequest(body.itemName().trim(), category.id(), body.quantity(), trim(body.preferences()),
                body.description().trim(), body.budget(), trim(body.notes()),
                files.requireOwnedFile(cart, body.referenceImageId()));
    }

    // ------------------------------------------------------------------ helpers

    CartView view(Cart cart, List<Notice> notices) {
        entityManager.flush();
        return views.cartView(cart, notices);
    }

    private CartView empty() {
        return new CartView(null, access.customerIdOrNull() == null, 0, 0, List.of(), List.of(),
                new CartDtos.CartSummary(0, com.apgift.common.util.Money.of(java.math.BigDecimal.ZERO),
                        com.apgift.common.util.Money.of(java.math.BigDecimal.ZERO), 0,
                        com.apgift.common.util.Money.of(java.math.BigDecimal.ZERO), false, List.of(),
                        "CALCULATED_AT_CHECKOUT", 0, false, com.apgift.common.util.Money.CURRENCY),
                List.of(), null);
    }

    private ProductSnapshot requireProduct(VariantSnapshot variant) {
        return catalog.findProduct(variant.productId()).orElseThrow(
                () -> new BusinessRuleException("PRODUCT_NOT_AVAILABLE", "This product is no longer available."));
    }

    private static boolean isStandardCandidate(CartItem item) {
        return item.getItemType() == CartItemType.PRODUCT && item.getState() == CartItemState.ACTIVE
                && !item.isCustomized();
    }

    private Optional<CartItem> findStandardLine(Cart cart, Long variantId, CartItem except) {
        return cart.getItems().stream().filter(i -> i != except && isStandardCandidate(i)
                && variantId.equals(i.getVariantId())).findFirst();
    }

    private Optional<CartItem> draftBox(Cart cart) {
        return cart.getItems().stream().filter(i -> i.getItemType() == CartItemType.GIFT_BOX
                && i.getState() == CartItemState.DRAFT).max(Comparator.comparing(CartItem::getId));
    }

    private CartItem topLevel(Cart cart, long itemId, CartItemType type) {
        return cart.getItems().stream().filter(i -> i.getId() == itemId && (type == null || i.getItemType() == type))
                .findFirst().orElseThrow(CartService::notFound);
    }

    private Optional<CartItem> findOwned(Cart cart, long itemId) {
        for (CartItem item : cart.getItems()) {
            if (item.getId() == itemId) {
                return Optional.of(item);
            }
            for (CartItem component : item.getComponents()) {
                if (component.getId() == itemId) {
                    return Optional.of(component);
                }
            }
        }
        return Optional.empty();
    }

    private static CartItem component(CartItem box, long componentId) {
        return box.getComponents().stream().filter(c -> c.getId() == componentId).findFirst()
                .orElseThrow(CartService::notFound);
    }

    private void checkLineQuantity(int quantity) {
        if (quantity < 1 || quantity > properties.maxLineQuantity()) {
            throw new BusinessRuleException("QUANTITY_LIMIT", "You can add up to " + properties.maxLineQuantity()
                    + " of one item. Contact us or send a bulk inquiry for more.");
        }
    }

    private void checkItemCount(Cart cart) {
        if (cart.getItems().size() >= properties.maxCartItems()) {
            throw new BusinessRuleException("CART_FULL", "Your cart is full. Remove an item to add another.");
        }
    }

    private void checkBoxUnits(CartItem box, int added) {
        int units = box.getComponents().stream().filter(c -> c.getItemType() == CartItemType.PRODUCT)
                .mapToInt(CartItem::getQuantity).sum();
        if (units + added > properties.maxGiftBoxUnits()) {
            throw new BusinessRuleException("GIFT_BOX_FULL",
                    "A gift box can hold up to " + properties.maxGiftBoxUnits() + " items.");
        }
    }

    /** Live availability check (nothing is reserved; Module 4 reserves at order confirmation). */
    private void checkStock(VariantSnapshot variant, int quantity) {
        if (variant.fulfilmentType() != FulfilmentType.STOCKED) {
            return;
        }
        StockAvailabilityProvider provider = stockProvider.getIfAvailable();
        if (provider == null) {
            return;
        }
        StockAvailability availability = provider.availabilityOf(List.of(variant.variantId()))
                .get(variant.variantId());
        if (availability == null || availability.status() == StockStatus.NOT_TRACKED
                || availability.availableQuantity() == null) {
            return;
        }
        if (availability.availableQuantity() <= 0) {
            throw new BusinessRuleException("OUT_OF_STOCK", "This item is out of stock right now.");
        }
        if (quantity > availability.availableQuantity()) {
            throw new BusinessRuleException("INSUFFICIENT_STOCK",
                    "This quantity is not available right now. Try a smaller quantity.");
        }
    }

    private static String option(String value, List<String> allowed, String name) {
        String trimmed = trim(value);
        if (trimmed == null) {
            return null;
        }
        if (!allowed.contains(trimmed)) {
            throw new BusinessRuleException("INVALID_OPTION", "Choose a listed " + name + ".");
        }
        return trimmed;
    }

    static String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "CART_ITEM_NOT_FOUND", "This cart item was not found.");
    }
}
