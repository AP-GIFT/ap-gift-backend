package com.apgift.personalization.cart;

import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.CategorySnapshot;
import com.apgift.catalog.api.CatalogLookupService.CustomizationFieldSnapshot;
import com.apgift.catalog.api.CatalogLookupService.ProductSnapshot;
import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.integration.StockAvailabilityProvider;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.catalog.product.PricingMode;
import com.apgift.common.util.Money;
import com.apgift.personalization.cart.CartDtos.BoxPersonalization;
import com.apgift.personalization.cart.CartDtos.CartSummary;
import com.apgift.personalization.cart.CartDtos.CartView;
import com.apgift.personalization.cart.CartDtos.CustomRequestView;
import com.apgift.personalization.cart.CartDtos.CustomizationValue;
import com.apgift.personalization.cart.CartDtos.GiftBoxView;
import com.apgift.personalization.cart.CartDtos.Issue;
import com.apgift.personalization.cart.CartDtos.Notice;
import com.apgift.personalization.cart.CartDtos.ProductLine;
import com.apgift.personalization.cart.CartDtos.SpecialRequestView;
import com.apgift.personalization.config.PersonalizationProperties;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Prices a cart with live catalog prices and live inventory availability (read-only, nothing is reserved).
 * Standard lines are fixed-price, not personalized products. Everything else is a custom request whose known
 * item prices are added up separately and whose unknown charges are listed, never counted as zero.
 */
@Component
public class CartViewBuilder {

    static final String PENDING_ITEM_PRICE = "Item price (quotation required)";
    static final String PENDING_CUSTOMIZATION = "Customization charge";
    static final String PENDING_PACKAGING = "Packaging";
    static final String PENDING_SOURCING = "Special item price and availability";

    private final CatalogLookupService catalog;
    private final ObjectProvider<StockAvailabilityProvider> stockProvider;
    private final CartFileService files;
    private final PersonalizationProperties properties;

    public CartViewBuilder(CatalogLookupService catalog, ObjectProvider<StockAvailabilityProvider> stockProvider,
            CartFileService files, PersonalizationProperties properties) {
        this.catalog = catalog;
        this.stockProvider = stockProvider;
        this.files = files;
        this.properties = properties;
    }

    /** Live prices and stock for a set of items (and their components). */
    final class Pricing {
        private final Map<Long, VariantSnapshot> variants = new HashMap<>();
        private final Map<Long, StockAvailability> stock = new HashMap<>();
        private final Map<Long, ProductSnapshot> products = new HashMap<>();
        private final Map<Long, Optional<CategorySnapshot>> categories = new HashMap<>();

        Pricing(Collection<CartItem> items) {
            Set<Long> ids = new HashSet<>();
            for (CartItem item : items) {
                collect(item, ids);
            }
            catalog.findVariants(ids).forEach(v -> variants.put(v.variantId(), v));
            List<Long> stocked = variants.values().stream()
                    .filter(v -> v.fulfilmentType() == FulfilmentType.STOCKED).map(VariantSnapshot::variantId).toList();
            StockAvailabilityProvider provider = stockProvider.getIfAvailable();
            if (provider != null && !stocked.isEmpty()) {
                stock.putAll(provider.availabilityOf(stocked));
            }
        }

        private void collect(CartItem item, Set<Long> ids) {
            if (item.getVariantId() != null) {
                ids.add(item.getVariantId());
            }
            item.getComponents().forEach(c -> collect(c, ids));
        }

        VariantSnapshot variant(Long id) {
            return variants.get(id);
        }

        /** Available units for a tracked stocked variant; null when not limited or unknown. */
        Integer available(VariantSnapshot v) {
            if (v.fulfilmentType() != FulfilmentType.STOCKED) {
                return null;
            }
            StockAvailability a = stock.get(v.variantId());
            if (a == null || a.status() == com.apgift.catalog.integration.StockStatus.NOT_TRACKED) {
                return null;
            }
            return a.availableQuantity() == null ? null : Math.max(0, a.availableQuantity());
        }

        String availability(VariantSnapshot v) {
            if (v.fulfilmentType() == FulfilmentType.MADE_TO_ORDER) {
                return "MADE_TO_ORDER";
            }
            StockAvailability a = stock.get(v.variantId());
            return a == null ? "UNKNOWN" : a.status().name();
        }

        ProductSnapshot product(long productId) {
            return products.computeIfAbsent(productId, id -> catalog.findProduct(id).orElse(null));
        }

        Optional<CategorySnapshot> category(Long id) {
            return id == null ? Optional.empty() : categories.computeIfAbsent(id, catalog::findCategory);
        }
    }

    Pricing pricing(Collection<CartItem> items) {
        return new Pricing(items);
    }

    public CartView cartView(Cart cart, List<Notice> notices) {
        List<CartItem> active = cart.activeItems();
        Pricing pricing = new Pricing(active);
        List<ProductLine> standard = new ArrayList<>();
        List<CustomRequestView> custom = new ArrayList<>();
        for (CartItem item : active) {
            switch (item.getItemType()) {
                case PRODUCT -> {
                    ProductLine line = productLine(item, pricing, false);
                    VariantSnapshot v = pricing.variant(item.getVariantId());
                    boolean customRequest = v != null
                            && (v.pricingMode() == PricingMode.QUOTATION_REQUIRED || item.isCustomized());
                    if (customRequest) {
                        List<String> pending = new ArrayList<>();
                        if (line.unitPrice() == null) {
                            pending.add(PENDING_ITEM_PRICE);
                        }
                        if (item.isCustomized()) {
                            pending.add(PENDING_CUSTOMIZATION);
                        }
                        custom.add(new CustomRequestView(item.getId(),
                                item.isCustomized() ? "CUSTOMIZED_PRODUCT" : "QUOTATION_PRODUCT", line.productName(),
                                line, null, null, line.lineTotal(), pending, line.issues()));
                    } else {
                        standard.add(line);
                    }
                }
                case GIFT_BOX -> {
                    GiftBoxView box = giftBox(item, pricing);
                    custom.add(new CustomRequestView(item.getId(), "GIFT_BOX", "Customized Gift Box", null, box, null,
                            box.knownSubtotal(), box.pendingCharges(), box.issues()));
                }
                case SPECIAL_REQUEST -> {
                    SpecialRequestView request = specialRequest(item, pricing);
                    custom.add(new CustomRequestView(item.getId(), "SPECIAL_REQUEST", request.itemName(), null, null,
                            request, null, List.of(PENDING_SOURCING), List.of()));
                }
                default -> throw new IllegalStateException("Unknown cart item type");
            }
        }
        BigDecimal standardSubtotal = Money.of(standard.stream().map(ProductLine::lineTotal)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal customKnown = Money.of(custom.stream().map(CustomRequestView::knownSubtotal)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add));
        Set<String> pending = new LinkedHashSet<>();
        custom.forEach(c -> pending.addAll(c.pendingCharges()));
        int blocking = (int) (standard.stream().flatMap(l -> l.issues().stream()).filter(Issue::blocking).count()
                + custom.stream().flatMap(c -> c.issues().stream()).filter(Issue::blocking).count());
        int itemCount = standard.size() + custom.size();
        CartSummary summary = new CartSummary(standard.size(), standardSubtotal, standardSubtotal, custom.size(),
                customKnown, !custom.isEmpty(), List.copyOf(pending), "CALCULATED_AT_CHECKOUT", blocking,
                itemCount > 0 && blocking == 0, Money.CURRENCY);
        return new CartView(cart.getPublicId(), cart.getCustomerUserId() == null, cart.getRevision(), itemCount,
                standard, custom, summary, notices == null ? List.of() : notices, cart.getUpdatedAt());
    }

    public GiftBoxView giftBox(CartItem box) {
        return giftBox(box, new Pricing(List.of(box)));
    }

    GiftBoxView giftBox(CartItem box, Pricing pricing) {
        List<ProductLine> lines = new ArrayList<>();
        List<SpecialRequestView> specials = new ArrayList<>();
        for (CartItem component : box.getComponents()) {
            if (component.getItemType() == CartItemType.PRODUCT) {
                lines.add(productLine(component, pricing, true));
            } else {
                specials.add(specialRequest(component, pricing));
            }
        }
        int units = lines.stream().mapToInt(ProductLine::quantity).sum();
        BigDecimal known = Money.of(lines.stream().map(ProductLine::lineTotal).filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        List<String> pending = new ArrayList<>(List.of(PENDING_PACKAGING, PENDING_CUSTOMIZATION));
        if (!specials.isEmpty()) {
            pending.add(PENDING_SOURCING);
        }
        List<Issue> issues = new ArrayList<>();
        lines.forEach(l -> l.issues().stream().filter(Issue::blocking)
                .map(i -> new Issue(i.code(), l.productName() + ": " + i.message(), true)).forEach(issues::add));
        if (lines.isEmpty()) {
            issues.add(new Issue("GIFT_BOX_EMPTY", "Add at least one gift to your box.", true));
        }
        if (blank(box.getBoxOccasion()) || blank(box.getBoxStyle())) {
            issues.add(new Issue("GIFT_BOX_DETAILS_REQUIRED", "Choose the occasion and the box preference.", true));
        }
        BoxPersonalization personalization = new BoxPersonalization(box.getBoxOccasion(), box.getBoxRelationship(),
                box.getBoxRecipientName(), box.getBoxStyle(), box.getBoxColour(), box.getBoxWrapping(),
                box.getGiftMessage(), box.getInstructions(), files.ref(box.getReferenceFileId()));
        return new GiftBoxView(box.getId(), box.getState().name(), lines, specials, personalization, units,
                properties.maxGiftBoxUnits(), known, pending, issues, issues.stream().noneMatch(Issue::blocking));
    }

    SpecialRequestView specialRequest(CartItem item, Pricing pricing) {
        String categoryName = pricing.category(item.getRequestCategoryId()).map(CategorySnapshot::name).orElse(null);
        return new SpecialRequestView(item.getId(), item.getParent() == null ? null : item.getParent().getId(),
                item.getRequestItemName(), item.getRequestCategoryId(), categoryName, item.getQuantity(),
                item.getRequestPreferences(), item.getRequestDescription(), Money.of(item.getRequestBudget()),
                item.getInstructions(), files.ref(item.getReferenceFileId()), "AWAITING_OWNER_REVIEW");
    }

    ProductLine productLine(CartItem item, Pricing pricing, boolean inBox) {
        VariantSnapshot v = pricing.variant(item.getVariantId());
        List<CustomizationValue> customization = item.getCustomizations().stream()
                .map(c -> new CustomizationValue(c.getFieldKey(), c.getFieldLabel(), c.getFieldType(),
                        c.getTextValue(), files.ref(c.getFileId())))
                .toList();
        if (v == null) {
            return new ProductLine(item.getId(), null, null, "Product no longer available", item.getVariantId(), null,
                    null, null, null, null, null, item.getQuantity(), properties.maxLineQuantity(), null, null,
                    Money.of(item.getAddedUnitPrice()), false, "UNKNOWN", customization,
                    List.of(new Issue("PRODUCT_NOT_AVAILABLE", "This product is no longer available.", true)));
        }
        List<Issue> issues = new ArrayList<>();
        BigDecimal unitPrice = Money.of(v.unitPrice());
        BigDecimal lineTotal = unitPrice == null ? null : Money.of(unitPrice.multiply(BigDecimal.valueOf(item.getQuantity())));
        Integer available = pricing.available(v); // used for checks only; stock quantities are never shown
        int max = properties.maxLineQuantity();
        if (!v.sellable()) {
            issues.add(new Issue("PRODUCT_NOT_AVAILABLE", "This product is no longer available.", true));
        } else if (available != null && available == 0) {
            issues.add(new Issue("OUT_OF_STOCK", "This item is out of stock. Remove it or choose another option.",
                    true));
        } else if (available != null && item.getQuantity() > available) {
            issues.add(new Issue("INSUFFICIENT_STOCK",
                    "This quantity is not available right now. Try a smaller quantity.", true));
        }
        if (inBox && (!v.giftBoxEligible() || v.pricingMode() != PricingMode.FIXED_PRICE)) {
            issues.add(new Issue("NOT_GIFT_BOX_ELIGIBLE", "This item can no longer be added to a gift box.", true));
        }
        boolean priceChanged = unitPrice != null && item.getAddedUnitPrice() != null
                && unitPrice.compareTo(item.getAddedUnitPrice()) != 0;
        if (priceChanged) {
            issues.add(new Issue("PRICE_CHANGED", "The price changed from " + Money.CURRENCY + " "
                    + Money.of(item.getAddedUnitPrice()).toPlainString() + " to " + Money.CURRENCY + " "
                    + unitPrice.toPlainString() + ".", false));
        }
        if (!inBox && v.personalisationRequired()) {
            ProductSnapshot product = pricing.product(v.productId());
            if (product != null) {
                Set<String> present = new HashSet<>();
                item.getCustomizations().forEach(c -> present.add(c.getFieldKey()));
                boolean missing = product.customizationFields().stream().filter(CustomizationFieldSnapshot::required)
                        .anyMatch(f -> !present.contains(f.key()));
                if (missing) {
                    issues.add(new Issue("CUSTOMIZATION_INCOMPLETE",
                            "Complete the required personalization details.", true));
                }
            }
        }
        return new ProductLine(item.getId(), v.productId(), v.productSlug(), v.productName(), v.variantId(),
                v.variantLabel(), v.size(), v.color(), v.sku(), v.imageUrl(), v.pricingMode().name(),
                item.getQuantity(), max, unitPrice, lineTotal, Money.of(item.getAddedUnitPrice()),
                priceChanged, pricing.availability(v), customization, issues);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
