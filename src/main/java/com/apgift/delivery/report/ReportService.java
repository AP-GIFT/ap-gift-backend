package com.apgift.delivery.report;

import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.Money;
import com.apgift.delivery.report.ReportDtos.Bucket;
import com.apgift.delivery.report.ReportDtos.Figure;
import com.apgift.delivery.report.ReportDtos.FinancialReport;
import com.apgift.delivery.report.ReportDtos.InventoryReport;
import com.apgift.delivery.report.ReportDtos.OrderProfitReport;
import com.apgift.delivery.report.ReportDtos.OrderProfitRow;
import com.apgift.delivery.report.ReportDtos.ProductSales;
import com.apgift.delivery.report.ReportDtos.Reconciliation;
import com.apgift.delivery.report.ReportDtos.SalesReport;
import com.apgift.delivery.report.ReportDtos.StockLine;
import com.apgift.finance.api.FinancialSummaryService;
import com.apgift.finance.api.FinancialSummaryService.FinancialSummary;
import com.apgift.finance.api.OrderCostingService;
import com.apgift.finance.api.OwnerGuard;
import com.apgift.finance.api.PaymentContracts.PaymentSummary;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.inventory.api.InventoryCostService;
import com.apgift.inventory.api.InventoryQueryService;
import com.apgift.inventory.stock.InventoryDtos.InventoryRow;
import com.apgift.orders.api.OrderContracts.OrderLine;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderQueryService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owner reports (A13). Nothing is stored: every figure is read from the module that owns it. Sales and order data come
 * from Module 4, stock and purchases from Module 6, payments, expenses and profit from Module 7 (Module 8 never
 * recalculates them). All reports use the same rules: inclusive Asia/Colombo dates, sales = orders confirmed in the
 * period, cancelled and declined orders excluded from sales, refunds reduce money received.
 */
@Service
public class ReportService {

    static final int MAX_RANGE_DAYS = 366;
    private static final Set<String> CLOSED = Set.of("CANCELLED", "DECLINED");

    private final OrderQueryService orders;
    private final FinancialSummaryService finance;
    private final OrderCostingService costing;
    private final PaymentObligationService payments;
    private final InventoryQueryService inventory;
    private final InventoryCostService inventoryCosts;
    private final CatalogLookupService catalog;
    private final BusinessTime time;

    public ReportService(OrderQueryService orders, FinancialSummaryService finance, OrderCostingService costing,
            PaymentObligationService payments, InventoryQueryService inventory, InventoryCostService inventoryCosts,
            CatalogLookupService catalog, BusinessTime time) {
        this.orders = orders;
        this.finance = finance;
        this.costing = costing;
        this.payments = payments;
        this.inventory = inventory;
        this.inventoryCosts = inventoryCosts;
        this.catalog = catalog;
        this.time = time;
    }

    /** Inclusive business-date range; defaults to this month up to today. */
    public record Range(LocalDate from, LocalDate to) {
    }

    public Range range(LocalDate requestedFrom, LocalDate requestedTo) {
        LocalDate to = requestedTo == null ? time.today() : requestedTo;
        LocalDate from = requestedFrom == null ? to.withDayOfMonth(1) : requestedFrom;
        if (from.isAfter(to)) {
            throw new BusinessRuleException("INVALID_DATE_RANGE", "The start date must be on or before the end date.");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            throw new BusinessRuleException("DATE_RANGE_TOO_LONG", "Choose a range of at most one year.");
        }
        return new Range(from, to);
    }

    /** Orders confirmed in the range (all statuses; callers exclude cancelled ones where the rule says so). */
    @Transactional(readOnly = true)
    public List<OrderSummary> confirmedOrders(Range r) {
        var zone = time.zone();
        return orders.confirmedBetween(r.from().atStartOfDay(zone).toInstant(),
                r.to().plusDays(1).atStartOfDay(zone).toInstant());
    }

    // ------------------------------------------------------------------ sales

    @Transactional(readOnly = true)
    public SalesReport sales(LocalDate fromDate, LocalDate toDate) {
        OwnerGuard.requireOwner();
        Range r = range(fromDate, toDate);
        List<OrderSummary> all = confirmedOrders(r);
        List<OrderSummary> valid = all.stream().filter(o -> !CLOSED.contains(o.status()) && o.total() != null).toList();
        FinancialSummary fin = finance.customerSummary(r.from(), r.to());
        BigDecimal sales = sum(valid.stream().map(OrderSummary::total));
        BigDecimal delivery = sum(valid.stream().map(OrderSummary::deliveryCharge));
        Map<Long, PaymentSummary> pay = payments.summariesForOrders(valid.stream().map(OrderSummary::orderId)
                .toList());
        BigDecimal outstanding = sum(pay.values().stream().map(PaymentSummary::outstanding));

        List<Bucket> byType = buckets(valid, OrderSummary::orderType, ReportService::pretty);
        List<Bucket> byStatus = buckets(valid, OrderSummary::status, ReportService::pretty);
        Map<String, List<OrderSummary>> byPay = valid.stream().collect(Collectors.groupingBy(o ->
                pay.containsKey(o.orderId()) ? pay.get(o.orderId()).status().name() : "NOT_DUE", LinkedHashMap::new,
                Collectors.toList()));
        List<Bucket> byPayment = byPay.entrySet().stream().map(e -> new Bucket(e.getKey(), pretty(e.getKey()),
                e.getValue().size(), sum(e.getValue().stream().map(OrderSummary::total)))).toList();

        // item values by category and product (line totals, delivery excluded)
        Map<Long, String> categoryOf = new HashMap<>(catalog.categoryNames(valid.stream()
                .flatMap(o -> o.lines().stream()).map(OrderLine::productId).filter(Objects::nonNull).distinct()
                .toList()));
        Map<String, BigDecimal[]> categories = new LinkedHashMap<>();
        Map<String, Object[]> products = new LinkedHashMap<>();
        for (OrderSummary o : valid) {
            for (OrderLine l : o.lines()) {
                if (l.lineTotal() == null) {
                    continue;
                }
                String category = l.productId() == null ? pretty(l.itemType())
                        : categoryOf.computeIfAbsent(l.productId(), id -> catalog.findProduct(id)
                                .map(p -> p.categoryName()).orElse("Other"));
                categories.computeIfAbsent(category, k -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
                categories.get(category)[0] = categories.get(category)[0].add(BigDecimal.valueOf(l.quantity()));
                categories.get(category)[1] = categories.get(category)[1].add(l.lineTotal());
                String key = l.productId() == null ? "item:" + l.title() : "p:" + l.productId();
                Object[] p = products.computeIfAbsent(key, k -> new Object[] {l.productId(), l.title(), 0L,
                        BigDecimal.ZERO});
                p[2] = (Long) p[2] + l.quantity();
                p[3] = ((BigDecimal) p[3]).add(l.lineTotal());
            }
        }
        List<Bucket> byCategory = categories.entrySet().stream()
                .map(e -> new Bucket(e.getKey(), e.getKey(), e.getValue()[0].longValue(), Money.of(e.getValue()[1])))
                .sorted(Comparator.comparing(Bucket::amount).reversed()).toList();
        List<ProductSales> top = products.values().stream()
                .map(p -> new ProductSales((Long) p[0], (String) p[1], (Long) p[2], Money.of((BigDecimal) p[3])))
                .sorted(Comparator.comparing(ProductSales::itemValue).reversed()).limit(10).toList();

        var c = fin.customers();
        Reconciliation rec = new Reconciliation("Sales total vs Payments module confirmed sales", sales,
                c.confirmedSales(), sales.compareTo(c.confirmedSales()) == 0);
        List<String> notes = new ArrayList<>(List.of(
                "Sales are orders confirmed between " + r.from() + " and " + r.to() + " (Asia/Colombo), valued at"
                        + " the confirmed order total including delivery. Cancelled and declined orders are excluded.",
                "Payments received are verified customer payments recorded in the period (cash view), which can"
                        + " belong to orders from other periods.",
                "Outstanding is what is still unpaid today on this period's orders.",
                "Category and product values are item values without delivery charges; custom quotation totals are"
                        + " not split by item."));
        if (!rec.reconciled()) {
            notes.add("The sales total differs from the Payments module figure. An order confirmed exactly at"
                    + " midnight can fall on different days; check the orders listed.");
        }
        return new SalesReport(r.from(), r.to(), Money.CURRENCY, valid.size(), all.size() - valid.size(), sales,
                delivery, valid.isEmpty() ? null : sales.divide(BigDecimal.valueOf(valid.size()), 2,
                        RoundingMode.HALF_UP), c.paymentsReceived(), c.refundsPaid(), c.netReceived(), outstanding,
                byType, byStatus, byPayment, byCategory, top, fin.daily(), rec, notes);
    }

    // ------------------------------------------------------------------ inventory

    @Transactional(readOnly = true)
    public InventoryReport inventory(LocalDate fromDate, LocalDate toDate) {
        OwnerGuard.requireOwner();
        Range r = range(fromDate, toDate);
        var summary = inventory.inventorySummary();
        List<InventoryRow> rows = inventory.allStock();
        List<StockLine> lines = rows.stream().filter(InventoryRow::tracked).map(ReportService::stockLine).toList();
        BigDecimal value = sum(lines.stream().map(StockLine::stockValue));
        long withoutCost = lines.stream().filter(l -> l.onHand() > 0 && l.averageUnitCost() == null).count();
        List<StockLine> attention = lines.stream()
                .filter(l -> "LOW_STOCK".equals(l.stockStatus()) || "OUT_OF_STOCK".equals(l.stockStatus()))
                .sorted(Comparator.comparingInt(StockLine::available)).toList();
        var purchases = inventoryCosts.purchaseCosts(r.from(), r.to()).stream()
                .filter(p -> !"CANCELLED".equals(p.receivingStatus().name())).toList();
        var ps = inventory.purchaseSummary();
        var zone = time.zone();
        var movements = inventory.movementTotals(r.from().atStartOfDay(zone).toInstant(),
                r.to().plusDays(1).atStartOfDay(zone).toInstant());
        List<String> notes = new ArrayList<>(List.of(
                "Stock figures are current (today); purchases and stock movements cover the selected period.",
                "Stock value = units on hand x current weighted-average cost (Inventory)."));
        if (withoutCost > 0) {
            notes.add(withoutCost + " variant(s) with stock have no recorded cost and are not included in the"
                    + " stock value.");
        }
        return new InventoryReport(r.from(), r.to(), Money.CURRENCY, summary.trackedProducts(),
                summary.trackedVariants(), summary.availableUnits(), summary.reservedUnits(),
                summary.lowStockVariants(), summary.outOfStockVariants(), value, withoutCost, purchases.size(),
                sum(purchases.stream().map(p -> p.totalCost())), ps.pendingReceipts(),
                ps.financeConnected() ? ps.outstandingSupplierPayments() : null, movements, attention, notes);
    }

    @Transactional(readOnly = true)
    public List<StockLine> stockLines() {
        OwnerGuard.requireOwner();
        return inventory.allStock().stream().map(ReportService::stockLine).toList();
    }

    private static StockLine stockLine(InventoryRow i) {
        BigDecimal value = i.averageUnitCost() == null ? null
                : Money.of(i.averageUnitCost().multiply(BigDecimal.valueOf(Math.max(0, i.onHandQuantity()))));
        return new StockLine(i.variantId(), i.productName(), i.variantLabel(), i.sku(), i.categoryName(),
                i.onHandQuantity(), i.reservedQuantity(), i.availableQuantity(), i.lowStockThreshold(),
                i.stockStatus() == null ? null : i.stockStatus().name(), i.averageUnitCost(), value);
    }

    // ------------------------------------------------------------------ financial

    @Transactional(readOnly = true)
    public FinancialReport financial(LocalDate fromDate, LocalDate toDate) {
        OwnerGuard.requireOwner();
        Range r = range(fromDate, toDate);
        FinancialSummary s = finance.summary(r.from(), r.to());
        List<Figure> figures = List.of(
                new Figure("SALES", "Total recorded sales", s.customers().confirmedSales(),
                        s.customers().confirmedOrders() + " confirmed order(s), cancellations excluded"),
                new Figure("PAYMENTS_RECEIVED", "Customer payments received", s.customers().netReceived(),
                        "Verified payments in the period less refunds"),
                new Figure("OUTSTANDING", "Outstanding customer payments", s.customers().outstandingNow(),
                        "Confirmed orders less payments, as of today"),
                new Figure("PURCHASES", "Total purchases", s.suppliers().incurred(),
                        "Supplier purchases in the period, cancellations excluded"),
                new Figure("GENERAL_EXPENSES", "General operating expenses", s.expenses().general(),
                        "Excludes order-linked direct costs"),
                new Figure("ORDER_PROFIT", "Estimated order profit", s.orderProfit().estimatedProfit(),
                        "Direct order profit; not business net profit"));
        return new FinancialReport(r.from(), r.to(), Money.CURRENCY, figures, s);
    }

    // ------------------------------------------------------------------ order profit

    @Transactional(readOnly = true)
    public OrderProfitReport orderProfit(LocalDate fromDate, LocalDate toDate) {
        OwnerGuard.requireOwner();
        Range r = range(fromDate, toDate);
        var zone = time.zone();
        List<OrderProfitRow> rows = new ArrayList<>();
        // same rule as Module 7: cancelled orders are not sales
        List<OrderSummary> open = confirmedOrders(r).stream().filter(o -> !CLOSED.contains(o.status())).toList();
        var costings = costing.costingsForOrders(open.stream().map(OrderSummary::orderId).toList());
        for (OrderSummary o : open) {
            Optional.ofNullable(costings.get(o.orderId())).filter(c -> c.sales() != null).ifPresent(c -> rows.add(
                    new OrderProfitRow(o.reference(), o.orderType(), o.status(),
                            o.confirmedAt().atZone(zone).toLocalDate(), c.sales().salesValue(),
                            c.estimated().totalCost(), c.estimated().profit(), c.estimated().marginPercent(),
                            c.actualComplete() ? c.actual().totalCost() : null, c.actual().profit(),
                            c.actual().marginPercent(), c.actualComplete(),
                            c.components().stream().collect(Collectors.toMap(x -> x.component(), x -> x.status(),
                                    (a, b) -> a, LinkedHashMap::new)), c.missing())));
        }
        var f = finance.summary(r.from(), r.to()).orderProfit();
        BigDecimal rowSales = sum(rows.stream().map(OrderProfitRow::salesValue));
        Reconciliation rec = new Reconciliation("Order sales value vs Payments module order profit", rowSales,
                f.salesValue(), rowSales.compareTo(f.salesValue()) == 0);
        List<String> notes = List.of(
                "Order profit = sales value - direct order costs (goods, outsourced jobs, courier, linked expenses),"
                        + " calculated by the Payments and Costing module. It is not business net profit.",
                "Actual profit is shown only when every cost of the order is recorded; otherwise the missing costs"
                        + " are listed.");
        return new OrderProfitReport(r.from(), r.to(), Money.CURRENCY, f.orders(), f.salesValue(), f.estimatedCost(),
                f.estimatedProfit(), f.estimatedMarginPercent(), f.completeOrders(), f.actualProfit(),
                f.actualMarginPercent(), f.incompleteOrders(), rows, rec, notes);
    }

    // ------------------------------------------------------------------ helpers

    private static List<Bucket> buckets(List<OrderSummary> list, Function<OrderSummary, String> key,
            Function<String, String> label) {
        return list.stream().collect(Collectors.groupingBy(key, LinkedHashMap::new, Collectors.toList())).entrySet()
                .stream().map(e -> new Bucket(e.getKey(), label.apply(e.getKey()), e.getValue().size(),
                        sum(e.getValue().stream().map(OrderSummary::total)))).toList();
    }

    static BigDecimal sum(java.util.stream.Stream<BigDecimal> values) {
        return Money.of(values.filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    static String pretty(String value) {
        if (value == null) {
            return "";
        }
        String s = value.toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
