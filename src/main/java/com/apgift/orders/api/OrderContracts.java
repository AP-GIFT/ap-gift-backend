package com.apgift.orders.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Records exchanged with Modules 5, 7 and 8. Use these instead of the order tables. */
public final class OrderContracts {

    private OrderContracts() {
    }

    /**
     * Module 5 confirms a custom request after the customer accepted the final quotation.
     *
     * @param acceptedTotal         final quotation total including delivery, LKR, scale <= 2
     * @param confirmedDeliveryDate the date the owner confirmed (validated with Module 8 confirmed-date rules)
     * @param quotationReference    Module 5 quotation reference, stored on the order
     * @param extraPreparationDays  outsourced job lead time for the delivery check, 0 if none
     * @param stockLines            catalog variants and quantities of the accepted quotation (substitutions and
     *                              changed quantities included); null reserves the order's own items
     */
    public record AcceptedQuotation(String orderReference, BigDecimal acceptedTotal, LocalDate confirmedDeliveryDate,
            String quotationReference, int extraPreparationDays,
            List<com.apgift.inventory.api.InventoryReservationService.StockLine> stockLines) {

        public AcceptedQuotation(String orderReference, BigDecimal acceptedTotal, LocalDate confirmedDeliveryDate,
                String quotationReference, int extraPreparationDays) {
            this(orderReference, acceptedTotal, confirmedDeliveryDate, quotationReference, extraPreparationDays,
                    null);
        }
    }

    /** Delivery events from Module 8 Part B. DISPATCHED issues stock; DELIVERED completes the order. */
    public enum DeliveryEvent {
        DISPATCHED,
        DELIVERED
    }

    public record OrderLine(String itemReference, String itemType, Long productId, Long variantId, String title,
            int quantity, BigDecimal unitPrice, BigDecimal lineTotal, boolean designRequired) {
    }

    /**
     * Read-only order summary for other modules (costing in Module 7, delivery records and reports in Module 8,
     * quotations in Module 5). Amounts are the authoritative snapshots; total is null for an unconfirmed custom
     * request.
     */
    public record OrderSummary(long orderId, String reference, String orderType, String status, long customerId,
            String customerName, String customerPhone, String recipientName, String recipientPhone,
            String addressText, String district, Long deliveryAreaId, String deliveryAreaName,
            BigDecimal deliveryCharge, LocalDate requestedDeliveryDate, LocalDate confirmedDeliveryDate,
            String paymentMethod, BigDecimal itemsSubtotal, BigDecimal knownItemsSubtotal, BigDecimal total,
            String currency, String quotationReference, Instant placedAt, Instant confirmedAt,
            List<OrderLine> lines) {
    }

    /** One customer-visible step of the order lifecycle (Module 8 tracking timeline). */
    public record TimelineEntry(String status, String label, String note, Instant at) {
    }
}


// package com.apgift.orders.api;

// import java.math.BigDecimal;
// import java.time.Instant;
// import java.time.LocalDate;
// import java.util.List;

// /** Records exchanged with Modules 5, 7 and 8. Use these instead of the order tables. */
// public final class OrderContracts {

//     private OrderContracts() {
//     }

//     /**
//      * Module 5 confirms a custom request after the customer accepted the final quotation.
//      *
//      * @param acceptedTotal         final quotation total including delivery, LKR, scale <= 2
//      * @param confirmedDeliveryDate the date the owner confirmed (validated with Module 8 confirmed-date rules)
//      * @param quotationReference    Module 5 quotation reference, stored on the order
//      * @param extraPreparationDays  outsourced job lead time for the delivery check, 0 if none
//      * @param stockLines            catalog variants and quantities of the accepted quotation (substitutions and
//      *                              changed quantities included); null reserves the order's own items
//      */
//     public record AcceptedQuotation(String orderReference, BigDecimal acceptedTotal, LocalDate confirmedDeliveryDate,
//             String quotationReference, int extraPreparationDays,
//             List<com.apgift.inventory.api.InventoryReservationService.StockLine> stockLines) {

//         public AcceptedQuotation(String orderReference, BigDecimal acceptedTotal, LocalDate confirmedDeliveryDate,
//                 String quotationReference, int extraPreparationDays) {
//             this(orderReference, acceptedTotal, confirmedDeliveryDate, quotationReference, extraPreparationDays,
//                     null);
//         }
//     }

//     /** Delivery events from Module 8 Part B. DISPATCHED issues stock; DELIVERED completes the order. */
//     public enum DeliveryEvent {
//         DISPATCHED,
//         DELIVERED
//     }

//     public record OrderLine(String itemReference, String itemType, Long productId, Long variantId, String title,
//             int quantity, BigDecimal unitPrice, BigDecimal lineTotal, boolean designRequired) {
//     }

//     /**
//      * Read-only order summary for other modules (costing in Module 7, delivery records and reports in Module 8,
//      * quotations in Module 5). Amounts are the authoritative snapshots; total is null for an unconfirmed custom
//      * request.
//      */
//     public record OrderSummary(long orderId, String reference, String orderType, String status, long customerId,
//             String customerName, String customerPhone, String recipientName, String recipientPhone,
//             String addressText, String district, Long deliveryAreaId, String deliveryAreaName,
//             BigDecimal deliveryCharge, LocalDate requestedDeliveryDate, LocalDate confirmedDeliveryDate,
//             String paymentMethod, BigDecimal itemsSubtotal, BigDecimal knownItemsSubtotal, BigDecimal total,
//             String currency, String quotationReference, Instant placedAt, Instant confirmedAt,
//             List<OrderLine> lines) {
//     }

//     /** One customer-visible step of the order lifecycle (Module 8 tracking timeline). */
//     public record TimelineEntry(String status, String label, String note, Instant at) {
//     }
// }


// package com.apgift.orders.api;

// import java.math.BigDecimal;
// import java.time.Instant;
// import java.time.LocalDate;
// import java.util.List;

// /** Records exchanged with Modules 5, 7 and 8. Use these instead of the order tables. */
// public final class OrderContracts {

//     private OrderContracts() {
//     }

//     /**
//      * Module 5 confirms a custom request after the customer accepted the final quotation.
//      *
//      * @param acceptedTotal         final quotation total including delivery, LKR, scale <= 2
//      * @param confirmedDeliveryDate the date the owner confirmed (validated with Module 8 confirmed-date rules)
//      * @param quotationReference    Module 5 quotation reference, stored on the order
//      * @param extraPreparationDays  outsourced job lead time for the delivery check, 0 if none
//      * @param stockLines            catalog variants and quantities of the accepted quotation (substitutions and
//      *                              changed quantities included); null reserves the order's own items
//      */
//     public record AcceptedQuotation(String orderReference, BigDecimal acceptedTotal, LocalDate confirmedDeliveryDate,
//             String quotationReference, int extraPreparationDays,
//             List<com.apgift.inventory.api.InventoryReservationService.StockLine> stockLines) {

//         public AcceptedQuotation(String orderReference, BigDecimal acceptedTotal, LocalDate confirmedDeliveryDate,
//                 String quotationReference, int extraPreparationDays) {
//             this(orderReference, acceptedTotal, confirmedDeliveryDate, quotationReference, extraPreparationDays,
//                     null);
//         }
//     }

//     /** Delivery events from Module 8 Part B. DISPATCHED issues stock; DELIVERED completes the order. */
//     public enum DeliveryEvent {
//         DISPATCHED,
//         DELIVERED
//     }

//     public record OrderLine(String itemReference, String itemType, Long productId, Long variantId, String title,
//             int quantity, BigDecimal unitPrice, BigDecimal lineTotal, boolean designRequired) {
//     }

//     /**
//      * Read-only order summary for other modules (costing in Module 7, delivery records and reports in Module 8,
//      * quotations in Module 5). Amounts are the authoritative snapshots; total is null for an unconfirmed custom
//      * request.
//      */
//     public record OrderSummary(long orderId, String reference, String orderType, String status, long customerId,
//             String customerName, String customerPhone, String recipientName, String recipientPhone,
//             String addressText, String district, Long deliveryAreaId, String deliveryAreaName,
//             BigDecimal deliveryCharge, LocalDate requestedDeliveryDate, LocalDate confirmedDeliveryDate,
//             String paymentMethod, BigDecimal itemsSubtotal, BigDecimal knownItemsSubtotal, BigDecimal total,
//             String currency, String quotationReference, Instant placedAt, Instant confirmedAt,
//             List<OrderLine> lines) {
//     }

//     /** One customer-visible step of the order lifecycle (Module 8 tracking timeline). */
//     public record TimelineEntry(String status, String label, String note, Instant at) {
//     }
// }


