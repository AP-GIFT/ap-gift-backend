package com.apgift.delivery.report;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.record.DeliveryDtos.DeliveryRow;
import com.apgift.delivery.record.DeliveryService;
import com.apgift.delivery.report.ReportDtos.Figure;
import com.apgift.delivery.report.ReportService.Range;
import com.apgift.finance.api.OwnerGuard;
import com.apgift.finance.api.PaymentContracts.PaymentSummary;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.orders.api.OrderContracts.OrderLine;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owner CSV exports (A13 Export Report, A15 Data Export). Owner only and audited. Exports use the same data and
 * rules as the reports and contain only what the business needs: no customer addresses, phone numbers or e-mail
 * addresses, no receipts and no bank details.
 */
@Service
public class ExportService {

    public enum ExportType {
        ORDERS("orders", "Orders"),
        SALES("sales", "Sales items"),
        DELIVERIES("deliveries", "Deliveries"),
        INVENTORY("inventory", "Inventory"),
        FINANCIAL("financial", "Financial summary"),
        ORDER_PROFIT("order-profit", "Order profit");

        private final String slug;
        private final String label;

        ExportType(String slug, String label) {
            this.slug = slug;
            this.label = label;
        }

        public String slug() {
            return slug;
        }

        public String label() {
            return label;
        }

        static ExportType of(String value) {
            for (ExportType t : values()) {
                if (t.slug.equalsIgnoreCase(value) || t.name().equalsIgnoreCase(value)) {
                    return t;
                }
            }
            throw new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_EXPORT", "Unknown export type.");
        }
    }

    public record ExportFile(String filename, byte[] content, int rows) {
    }

    public record ExportTypeView(String type, String label, boolean dateRange) {
    }

    private final ReportService reports;
    private final DeliveryService deliveries;
    private final PaymentObligationService payments;
    private final BusinessTime time;
    private final AuditLogService audit;

    public ExportService(ReportService reports, DeliveryService deliveries, PaymentObligationService payments,
            BusinessTime time, AuditLogService audit) {
        this.reports = reports;
        this.deliveries = deliveries;
        this.payments = payments;
        this.time = time;
        this.audit = audit;
    }

    public List<ExportTypeView> types() {
        OwnerGuard.requireOwner();
        return java.util.Arrays.stream(ExportType.values())
                .map(t -> new ExportTypeView(t.slug(), t.label(), t != ExportType.INVENTORY)).toList();
    }

    // Not read-only: every export writes a DATA_EXPORTED audit event in the same transaction. A read-only
    // transaction made PostgreSQL reject that insert, so every export failed with HTTP 500.
    @Transactional
    public ExportFile export(String type, LocalDate from, LocalDate to) {
        OwnerGuard.requireOwner();
        ExportType t = ExportType.of(type);
        Range r = reports.range(from, to);
        CsvWriter csv = new CsvWriter(time.zone());
        int rows = switch (t) {
            case ORDERS -> orders(csv, r);
            case SALES -> sales(csv, r);
            case DELIVERIES -> deliveries(csv, r);
            case INVENTORY -> inventory(csv);
            case FINANCIAL -> financial(csv, r);
            case ORDER_PROFIT -> orderProfit(csv, r);
        };
        audit.record("DATA_EXPORTED", "EXPORT", t.slug(), Map.of("type", t.slug(), "from", r.from().toString(),
                "to", r.to().toString(), "rows", rows));
        String name = t == ExportType.INVENTORY ? "ap-gift-inventory-" + time.today() + ".csv"
                : "ap-gift-" + t.slug() + "-" + r.from() + "-to-" + r.to() + ".csv";
        return new ExportFile(name, csv.bytes(), rows);
    }

    private int orders(CsvWriter csv, Range r) {
        List<OrderSummary> list = reports.confirmedOrders(r);
        Map<Long, PaymentSummary> pay = payments.summariesForOrders(list.stream().map(OrderSummary::orderId).toList());
        csv.row("Order reference", "Order type", "Order status", "Placed at", "Confirmed at", "Customer name",
                "Payment method", "Payment status", "Delivery area", "Requested delivery date",
                "Confirmed delivery date", "Items subtotal (LKR)", "Delivery charge (LKR)", "Order total (LKR)",
                "Paid (LKR)", "Outstanding (LKR)", "Counted in sales");
        for (OrderSummary o : list) {
            PaymentSummary p = pay.get(o.orderId());
            csv.row(o.reference(), o.orderType(), o.status(), o.placedAt(), o.confirmedAt(), o.customerName(),
                    o.paymentMethod(), p == null ? "NOT_DUE" : p.status().name(), o.deliveryAreaName(),
                    o.requestedDeliveryDate(), o.confirmedDeliveryDate(), o.itemsSubtotal(), o.deliveryCharge(),
                    o.total(), p == null ? null : p.amountPaid(), p == null ? null : p.outstanding(),
                    !"CANCELLED".equals(o.status()) && !"DECLINED".equals(o.status()));
        }
        return list.size();
    }

    private int sales(CsvWriter csv, Range r) {
        csv.row("Order reference", "Confirmed on", "Order type", "Item reference", "Item type", "Item",
                "Quantity", "Unit price (LKR)", "Line total (LKR)");
        int n = 0;
        var zone = time.zone();
        for (OrderSummary o : reports.confirmedOrders(r)) {
            if ("CANCELLED".equals(o.status()) || "DECLINED".equals(o.status())) {
                continue;
            }
            for (OrderLine l : o.lines()) {
                csv.row(o.reference(), o.confirmedAt().atZone(zone).toLocalDate(), o.orderType(), l.itemReference(),
                        l.itemType(), l.title(), l.quantity(), l.unitPrice(), l.lineTotal());
                n++;
            }
        }
        return n;
    }

    private int deliveries(CsvWriter csv, Range r) {
        List<DeliveryRow> rows = deliveries.list(new DeliveryService.Filter(null, null, null, r.from(), r.to()))
                .rows();
        csv.row("Order reference", "Order status", "Delivery status", "Recipient", "Delivery area", "District",
                "Requested date", "Confirmed date", "Courier", "Courier tracking reference", "Handed over at",
                "Courier cost recorded");
        for (DeliveryRow d : rows) {
            csv.row(d.orderReference(), d.orderStatus(), d.deliveryStatusLabel(), d.recipientName(),
                    d.deliveryArea(), d.district(), d.requestedDate(), d.confirmedDate(), d.courierName(),
                    d.trackingReference(), d.handedOverAt(), d.courierCostRecorded());
        }
        return rows.size();
    }

    private int inventory(CsvWriter csv) {
        var lines = reports.stockLines();
        csv.row("Variant id", "Product", "Variant", "SKU", "Category", "On hand", "Reserved", "Available",
                "Low stock threshold", "Stock status", "Average unit cost (LKR)", "Stock value (LKR)");
        lines.forEach(l -> csv.row(l.variantId(), l.productName(), l.variantLabel(), l.sku(), l.categoryName(),
                l.onHand(), l.reserved(), l.available(), l.lowStockThreshold(), l.stockStatus(), l.averageUnitCost(),
                l.stockValue()));
        return lines.size();
    }

    private int financial(CsvWriter csv, Range r) {
        var report = reports.financial(r.from(), r.to());
        var s = report.summary();
        csv.row("Figure", "Amount (LKR)", "Basis");
        for (Figure f : report.figures()) {
            csv.row(f.label(), f.amount(), f.basis());
        }
        csv.row("Refunds paid", s.customers().refundsPaid(), "Refunds recorded in the period");
        csv.row("Paid to suppliers", s.suppliers().paid(), "Supplier payments in the period");
        csv.row("Outstanding to suppliers", s.suppliers().outstandingNow(), "As of today");
        csv.row("Outsourced job costs", s.serviceProviders().incurred(), "Actual job costs recorded in the period");
        csv.row("Paid to service providers", s.serviceProviders().paid(), "Provider payments in the period");
        csv.row("Order-linked direct costs", s.expenses().directOrderCosts(), "Expenses linked to orders");
        csv.row("Money in", s.cash().moneyIn(), "Cash view, not profit");
        csv.row("Money out", s.cash().moneyOut(), "Suppliers, providers, expenses and refunds");
        csv.row("Net cash movement", s.cash().net(), "Cash view, not profit");
        s.expenses().generalByCategory().forEach((k, v) -> csv.row("Expenses: " + k, v, "General expense category"));
        return report.figures().size() + 9 + s.expenses().generalByCategory().size();
    }

    private int orderProfit(CsvWriter csv, Range r) {
        var report = reports.orderProfit(r.from(), r.to());
        csv.row("Order reference", "Order type", "Order status", "Confirmed on", "Sales value (LKR)",
                "Estimated cost (LKR)", "Estimated profit (LKR)", "Estimated margin %", "Actual cost (LKR)",
                "Actual profit (LKR)", "Actual margin %", "Actual costing complete", "Missing costs");
        report.rows().forEach(o -> csv.row(o.orderReference(), o.orderType(), o.orderStatus(), o.confirmedOn(),
                o.salesValue(), o.estimatedCost(), o.estimatedProfit(), o.estimatedMarginPercent(), o.actualCost(),
                o.actualProfit(), o.actualMarginPercent(), o.actualComplete(),
                o.missing().isEmpty() ? null : String.join("; ", o.missing())));
        return report.rows().size();
    }
}
