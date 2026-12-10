package com.apgift.quotations.quotation;

import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.common.exception.ApiException;
import com.apgift.delivery.api.DeliveryContracts.DeliveryCheck;
import com.apgift.delivery.api.DeliveryContracts.DeliveryQuote;
import com.apgift.delivery.api.DeliveryValidationService;
import com.apgift.inventory.api.InventoryQueryService;
import com.apgift.inventory.api.InventoryQueryService.VariantStock;
import com.apgift.inventory.api.InventoryReservationService.StockLine;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.quotations.quotation.QuotationDtos.Availability;
import com.apgift.quotations.quotation.QuotationDtos.LineCheck;
import com.apgift.quotations.quotation.QuotationDtos.ValidationView;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Product availability (Modules 2 and 6) and delivery feasibility (Module 8) checks for a quotation version. Read-only:
 * stock is reserved only by Module 4 when the accepted quotation confirms the order.
 */
@Component
public class QuotationChecks {

    private final CatalogLookupService catalog;
    private final InventoryQueryService stock;
    private final DeliveryValidationService delivery;

    public QuotationChecks(CatalogLookupService catalog, InventoryQueryService stock,
            DeliveryValidationService delivery) {
        this.catalog = catalog;
        this.stock = stock;
        this.delivery = delivery;
    }

    /** Per-line availability for the owner editor, keyed by line number. */
    public Map<Integer, Availability> availability(List<QuotationItem> items) {
        Map<Long, Integer> needed = neededPerVariant(items);
        Map<Long, VariantSnapshot> variants = variants(needed);
        Map<Long, VariantStock> stocks = stock.stockOf(needed.keySet());
        Map<Integer, Availability> result = new LinkedHashMap<>();
        for (QuotationItem item : items) {
            result.put(item.getLineNumber(), availability(item.getVariantId(), needed, variants, stocks));
        }
        return result;
    }

    private static Availability availability(Long variantId, Map<Long, Integer> needed,
            Map<Long, VariantSnapshot> variants, Map<Long, VariantStock> stocks) {
        if (variantId == null) {
            return new Availability(false, null, true, true, "Special item: no catalog stock.");
        }
        VariantSnapshot v = variants.get(variantId);
        if (v == null || !v.sellable()) {
            return new Availability(false, null, false, false, "This product is not available for sale.");
        }
        if (v.fulfilmentType() != FulfilmentType.STOCKED) {
            return new Availability(false, null, true, true, "Made to order.");
        }
        VariantStock s = stocks.get(variantId);
        boolean tracked = s == null || s.tracked();
        int available = s == null ? 0 : s.available();
        boolean sufficient = !tracked || available >= needed.get(variantId);
        return new Availability(tracked, tracked ? available : null, sufficient, true, sufficient ? null
                : "Only " + available + " unit(s) available.");
    }

    /** Full check used by "Check Availability", before sending and again before acceptance. */
    public ValidationView validate(Quotation q, OrderSummary order) {
        Map<Integer, Availability> availability = availability(q.getItems());
        List<LineCheck> lines = new ArrayList<>();
        boolean ok = !q.getItems().isEmpty();
        for (QuotationItem item : q.getItems()) {
            Availability a = availability.get(item.getLineNumber());
            boolean lineOk = a.sellable() && a.sufficient();
            ok &= lineOk;
            lines.add(new LineCheck(item.getLineNumber(), item.getTitle(), lineOk, lineOk ? null : a.message()));
        }
        boolean deliveryOk = false;
        String deliveryMessage;
        LocalDate earliest = null;
        java.math.BigDecimal areaCharge = null;
        if (q.getProposedDeliveryDate() == null) {
            deliveryMessage = "Choose the proposed delivery date.";
        } else {
            try {
                DeliveryQuote quote = checkDelivery(q, order, q.getProposedDeliveryDate());
                deliveryOk = true;
                earliest = quote.earliestDate();
                areaCharge = quote.deliveryCharge();
                deliveryMessage = null;
            } catch (ApiException e) {
                deliveryMessage = e.getMessage();
            }
        }
        return new ValidationView(ok && deliveryOk, deliveryOk, deliveryMessage, earliest, areaCharge, lines);
    }

    /** Module 8 confirmed-date rules for the order's destination and the quotation's items. Throws 422 if invalid. */
    public DeliveryQuote checkDelivery(Quotation q, OrderSummary order, LocalDate date) {
        List<Long> variantIds = q.getItems().stream().map(QuotationItem::getVariantId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        return delivery.validateConfirmedDate(new DeliveryCheck(order.deliveryAreaId(),
                order.deliveryAreaId() == null ? order.district() : null, null, date, variantIds, List.of(),
                q.getExtraPreparationDays()));
    }

    /** Aggregated catalog stock lines of the quotation (for Module 4 reservation). */
    public static List<StockLine> stockLines(Quotation q) {
        return neededPerVariant(q.getItems()).entrySet().stream()
                .map(e -> new StockLine(e.getKey(), e.getValue())).toList();
    }

    public Map<Long, VariantSnapshot> variants(Map<Long, Integer> needed) {
        return catalog.findVariants(needed.keySet()).stream()
                .collect(Collectors.toMap(VariantSnapshot::variantId, Function.identity()));
    }

    static Map<Long, Integer> neededPerVariant(List<QuotationItem> items) {
        Map<Long, Integer> needed = new LinkedHashMap<>();
        for (QuotationItem i : items) {
            if (i.getVariantId() != null) {
                needed.merge(i.getVariantId(), i.getQuantity(), Integer::sum);
            }
        }
        return needed;
    }
}
