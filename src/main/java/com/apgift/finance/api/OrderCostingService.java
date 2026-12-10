package com.apgift.finance.api;

import com.apgift.common.util.Money;
import com.apgift.finance.api.CourierCostProvider.CourierCost;
import com.apgift.finance.expense.ExpenseService;
import com.apgift.finance.expense.ExpenseService.ExpenseView;
import com.apgift.finance.payable.PayableService;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.finance.payment.PaymentChannel;
import com.apgift.finance.payment.PaymentObligation;
import com.apgift.finance.payment.PaymentObligationRepository;
import com.apgift.finance.payment.PaymentTransaction;
import com.apgift.finance.payment.PaymentTransactionRepository;
import com.apgift.finance.payment.TransactionKind;
import com.apgift.inventory.api.InventoryCostService;
import com.apgift.inventory.api.InventoryCostService.IssuedCost;
import com.apgift.inventory.api.InventoryReservationService;
import com.apgift.inventory.api.InventoryReservationService.ReservedLine;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderQueryService;
import com.apgift.quotations.api.OutsourcedCostService;
import com.apgift.quotations.api.QuotationContracts.JobCost;
import com.apgift.quotations.api.QuotationContracts.OrderJobCosts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Direct order costing and order profit (A04/A05 costing panel, reports). Owner only. Module 7 is the only place these
 * figures are calculated; every input comes from the module that owns it:
 *
 * <ul>
 *   <li>Sales value: the authoritative confirmed order total from Module 4, less refunds recorded in Module 7.</li>
 *   <li>Goods: Module 6 issued cost snapshots (actual) or current weighted-average cost of reserved stock
 *       (estimate).</li>
 *   <li>Outsourced work: Module 5 job actual cost, or the job's estimated cost while no actual is recorded.</li>
 *   <li>Courier: Module 8 actual courier cost ({@link CourierCostProvider}); otherwise the fee a courier deducted from a
 *       COD remittance; otherwise NOT_RECORDED. Never invented.</li>
 *   <li>Other direct costs: expenses the owner linked to the order (each counted once, only here).</li>
 * </ul>
 *
 * <p>Order profit = sales value - total direct order costs. Margin = profit / sales value x 100 (2 decimals,
 * HALF_UP; null when the sales value is zero). Actual profit is only given when every cost is actual; otherwise it is
 * null and the missing parts are listed. Order profit is not business net profit: general expenses are excluded.
 */
@Service
public class OrderCostingService {

    /** Module 4 reserves and issues order stock under this reference type (OrderLifecycleService.STOCK_REF). */
    static final String ORDER_STOCK_REF = "ORDER";
    private static final Set<String> CLOSED = Set.of("CANCELLED", "DECLINED");

    private final OrderQueryService orders;
    private final InventoryCostService inventoryCosts;
    private final InventoryReservationService reservations;
    private final OutsourcedCostService jobCosts;
    private final ObjectProvider<CourierCostProvider> courierCosts;
    private final ExpenseService expenses;
    private final PayableService payables;
    private final PaymentObligationRepository obligations;
    private final PaymentTransactionRepository transactions;

    public OrderCostingService(OrderQueryService orders, InventoryCostService inventoryCosts,
            InventoryReservationService reservations, OutsourcedCostService jobCosts,
            ObjectProvider<CourierCostProvider> courierCosts, ExpenseService expenses, PayableService payables,
            PaymentObligationRepository obligations, PaymentTransactionRepository transactions) {
        this.orders = orders;
        this.inventoryCosts = inventoryCosts;
        this.reservations = reservations;
        this.jobCosts = jobCosts;
        this.courierCosts = courierCosts;
        this.expenses = expenses;
        this.payables = payables;
        this.obligations = obligations;
        this.transactions = transactions;
    }

    /**
     * One cost component. status: ACTUAL, ESTIMATED (no actual yet), NOT_RECORDED (needed but no figure),
     * NOT_APPLICABLE.
     */
    public record CostComponent(String component, String label, BigDecimal estimated, BigDecimal actual,
            String status, String source) {
    }

    /** basis: ISSUED_SNAPSHOT, CURRENT_AVERAGE (estimate) or UNKNOWN_COST. */
    public record GoodsLine(long variantId, int quantity, BigDecimal unitCost, BigDecimal totalCost, String basis) {
    }

    public record JobLine(String jobReference, String jobType, String status, String providerName,
            BigDecimal estimatedCost, BigDecimal actualCost, BigDecimal paidToProvider) {
    }

    public record SalesValue(BigDecimal confirmedTotal, BigDecimal refunds, BigDecimal retainedPayments,
            BigDecimal salesValue, String basis) {
    }

    public record Profit(BigDecimal totalCost, BigDecimal profit, BigDecimal marginPercent) {
    }

    /**
     * @param estimated    every component at its actual figure when recorded, otherwise its estimate
     * @param actual       only actual figures; profit and margin null until actualComplete
     * @param missing      what is still needed for a complete actual costing
     */
    public record OrderCosting(String orderReference, String orderType, String orderStatus, String currency,
            SalesValue sales, List<CostComponent> components, List<GoodsLine> goods, List<JobLine> jobs,
            List<ExpenseView> directExpenses, Profit estimated, Profit actual, BigDecimal actualCostsRecorded,
            boolean actualComplete, List<String> missing, List<String> notes) {
    }

    @Transactional(readOnly = true)
    public OrderCosting costingForReference(String orderReference) {
        OwnerGuard.requireOwner();
        return costing(orders.requireByReference(orderReference));
    }

    @Transactional(readOnly = true)
    public Optional<OrderCosting> costingForOrder(long orderId) {
        OwnerGuard.requireOwner();
        return orders.findById(orderId).map(this::costing);
    }

    /**
     * Costing of many orders at once, keyed by order id (ids of unknown orders are left out). Every input is read with
     * one query per module for all the orders, so reports cost a fixed number of queries whatever the order count.
     */
    @Transactional(readOnly = true)
    public Map<Long, OrderCosting> costingsForOrders(Collection<Long> orderIds) {
        OwnerGuard.requireOwner();
        return costings(orders.findAllById(orderIds));
    }

    Map<Long, OrderCosting> costings(Collection<OrderSummary> list) {
        Inputs in = load(list);
        Map<Long, OrderCosting> result = new LinkedHashMap<>();
        list.forEach(o -> result.put(o.orderId(), costing(o, in)));
        return result;
    }

    OrderCosting costing(OrderSummary order) {
        return costing(order, load(List.of(order)));
    }

    /** What costing needs from every module, read in bulk for a set of orders. */
    private record Inputs(Map<Long, PaymentObligation> obligations, Map<Long, List<PaymentTransaction>> transactions,
            Map<String, List<IssuedCost>> issued, Map<String, List<ReservedLine>> reserved,
            Map<Long, BigDecimal> averages, Map<Long, OrderJobCosts> jobs, Map<Long, BigDecimal> paidPerJob,
            boolean courierConnected, Map<Long, CourierCost> courier, Map<Long, List<ExpenseView>> expenses) {

        List<PaymentTransaction> transactionsOf(long orderId) {
            PaymentObligation o = obligations.get(orderId);
            return o == null ? List.of() : transactions.getOrDefault(o.getId(), List.of());
        }
    }

    private Inputs load(Collection<OrderSummary> list) {
        List<Long> ids = list.stream().map(OrderSummary::orderId).distinct().toList();
        List<String> refs = list.stream().map(OrderSummary::reference).distinct().toList();
        Map<Long, PaymentObligation> obligationByOrder = ids.isEmpty() ? Map.of()
                : obligations.findByOrderIdIn(ids).stream()
                        .collect(Collectors.toMap(PaymentObligation::getOrderId, o -> o, (a, b) -> a));
        Map<Long, List<PaymentTransaction>> txs = obligationByOrder.isEmpty() ? Map.of()
                : transactions.findByObligationIdIn(obligationByOrder.values().stream().map(PaymentObligation::getId)
                        .toList()).stream()
                        .sorted(Comparator.comparing(PaymentTransaction::getCreatedAt))
                        .collect(Collectors.groupingBy(PaymentTransaction::getObligationId));
        Map<String, List<IssuedCost>> issued = inventoryCosts.issuedCosts(ORDER_STOCK_REF, refs);
        Map<String, List<ReservedLine>> reserved = reservations.reservationsOf(ORDER_STOCK_REF, refs);
        Map<Long, BigDecimal> averages = inventoryCosts.currentAverageCosts(reserved.values().stream()
                .flatMap(List::stream).map(ReservedLine::variantId).distinct().toList());
        Map<Long, OrderJobCosts> jobs = jobCosts.costsForOrders(ids);
        Map<Long, BigDecimal> paid = payables.paidPerJob(jobs.values().stream().flatMap(j -> j.jobs().stream())
                .map(JobCost::jobId).toList());
        CourierCostProvider provider = courierCosts.getIfAvailable();
        Map<Long, CourierCost> courier = provider == null || ids.isEmpty() ? Map.of()
                : provider.actualCourierCosts(ids);
        return new Inputs(obligationByOrder, txs, issued, reserved, averages, jobs, paid, provider != null, courier,
                expenses.directCostsForOrders(ids));
    }

    private OrderCosting costing(OrderSummary order, Inputs in) {
        List<String> missing = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<CostComponent> components = new ArrayList<>();

        // ---- sales value (Module 4 total, Module 7 refunds)
        SalesValue sales = salesValue(order, in, notes);

        // ---- goods (Module 6)
        List<GoodsLine> goods = new ArrayList<>();
        CostComponent goodsComponent = goods(order, in, goods, missing);
        components.add(goodsComponent);

        // ---- outsourced jobs (Module 5)
        OrderJobCosts jc = in.jobs().get(order.orderId());
        List<JobLine> jobs = jc.jobs().stream().map(j -> new JobLine(j.jobReference(), j.jobType(), j.status(),
                j.providerName(), j.estimatedCost(), j.actualCost(), in.paidPerJob().get(j.jobId()))).toList();
        components.add(jobsComponent(jc, missing));

        // ---- courier (Module 8, else COD remittance deduction)
        components.add(courier(order, in, missing));

        // ---- other direct costs (order-linked expenses)
        List<ExpenseView> direct = in.expenses().getOrDefault(order.orderId(), List.of());
        BigDecimal directTotal = Money.of(direct.stream().map(ExpenseView::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        components.add(new CostComponent("DIRECT_EXPENSES", "Other direct costs (linked expenses)", directTotal,
                directTotal, direct.isEmpty() ? "NOT_APPLICABLE" : "ACTUAL",
                direct.size() + " linked expense(s)"));

        BigDecimal estimatedCost = Money.of(components.stream().map(CostComponent::estimated)
                .filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal actualRecorded = Money.of(components.stream().map(CostComponent::actual)
                .filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add));
        boolean complete = missing.isEmpty();
        BigDecimal salesValue = sales == null ? null : sales.salesValue();
        Profit estimated = profit(salesValue, estimatedCost);
        Profit actual = complete ? profit(salesValue, actualRecorded) : new Profit(null, null, null);
        if (salesValue == null) {
            notes.add("The order has no confirmed total yet, so profit cannot be calculated.");
        }
        if (components.stream().anyMatch(c -> "NOT_RECORDED".equals(c.status()))) {
            notes.add("Costs marked 'not recorded' are excluded from the estimate; the estimated profit is higher"
                    + " than it will be once they are recorded.");
        }
        notes.add("Order profit = sales value - direct order costs. It is not business net profit: general"
                + " expenses are not included.");
        return new OrderCosting(order.reference(), order.orderType(), order.status(), Money.CURRENCY, sales,
                components, goods, jobs, direct, estimated, actual, actualRecorded, complete, missing, notes);
    }

    private SalesValue salesValue(OrderSummary order, Inputs in, List<String> notes) {
        if (order.total() == null) {
            return null;
        }
        List<PaymentTransaction> txs = in.transactionsOf(order.orderId());
        BigDecimal refunds = Money.of(txs.stream().filter(t -> t.getKind() == TransactionKind.REFUND)
                .map(PaymentTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal retained = OutstandingBalance.netPaid(txs);
        BigDecimal total = Money.of(order.total());
        if (CLOSED.contains(order.status())) {
            notes.add("The order is " + order.status().toLowerCase() + ": its sales value is only the money kept"
                    + " (payments less refunds).");
            return new SalesValue(total, refunds, retained, retained, "RETAINED_PAYMENTS");
        }
        BigDecimal value = total.subtract(refunds);
        return new SalesValue(total, refunds, retained, Money.of(value.signum() < 0 ? BigDecimal.ZERO : value),
                "CONFIRMED_TOTAL_LESS_REFUNDS");
    }

    private CostComponent goods(OrderSummary order, Inputs in, List<GoodsLine> goods, List<String> missing) {
        List<IssuedCost> issued = in.issued().getOrDefault(order.reference(), List.of());
        if (!issued.isEmpty()) {
            boolean unknown = false;
            BigDecimal total = BigDecimal.ZERO;
            for (IssuedCost i : issued) {
                if (i.unitCost() == null) {
                    unknown = true;
                    goods.add(new GoodsLine(i.variantId(), i.quantity(), null, null, "UNKNOWN_COST"));
                } else {
                    total = total.add(i.totalCost());
                    goods.add(new GoodsLine(i.variantId(), i.quantity(), Money.of(i.unitCost()),
                            Money.of(i.totalCost()), "ISSUED_SNAPSHOT"));
                }
            }
            if (unknown) {
                missing.add("Some issued stock has no recorded acquisition cost (Inventory).");
            }
            return new CostComponent("GOODS", "Stock items (acquisition cost)", Money.of(total),
                    unknown ? null : Money.of(total), unknown ? "NOT_RECORDED" : "ACTUAL",
                    "Inventory issue snapshot");
        }
        List<ReservedLine> reserved = in.reserved().getOrDefault(order.reference(), List.of());
        if (reserved.isEmpty()) {
            return new CostComponent("GOODS", "Stock items (acquisition cost)", null, null, "NOT_APPLICABLE",
                    "No stock reserved or issued");
        }
        Map<Long, BigDecimal> averages = in.averages();
        BigDecimal total = BigDecimal.ZERO;
        boolean unknown = false;
        for (ReservedLine r : reserved) {
            BigDecimal avg = averages.get(r.variantId());
            if (avg == null) {
                unknown = true;
                goods.add(new GoodsLine(r.variantId(), r.quantity(), null, null, "UNKNOWN_COST"));
            } else {
                BigDecimal line = Money.of(avg.multiply(BigDecimal.valueOf(r.quantity())));
                total = total.add(line);
                goods.add(new GoodsLine(r.variantId(), r.quantity(), Money.of(avg), line, "CURRENT_AVERAGE"));
            }
        }
        missing.add("Stock is reserved but not issued yet: the actual cost is fixed when the order leaves the shop.");
        return new CostComponent("GOODS", "Stock items (acquisition cost)", Money.of(total), null,
                unknown ? "NOT_RECORDED" : "ESTIMATED", "Current weighted-average cost of reserved stock");
    }

    private static CostComponent jobsComponent(OrderJobCosts jc, List<String> missing) {
        if (jc.jobs().isEmpty()) {
            return new CostComponent("OUTSOURCED", "Outsourced and preparation jobs", null, null, "NOT_APPLICABLE",
                    "No jobs");
        }
        BigDecimal estimate = Money.of(jc.actualTotal().add(jc.estimatedOpenTotal()));
        long withoutAnyFigure = jc.jobs().stream().filter(j -> j.actualCost() == null && j.estimatedCost() == null
                && !"CANCELLED".equals(j.status())).count();
        if (jc.jobsWithoutActual() > 0) {
            missing.add(jc.jobsWithoutActual() + " job(s) have no actual cost recorded yet (Outsourced jobs).");
        }
        String status = jc.jobsWithoutActual() == 0 ? "ACTUAL" : withoutAnyFigure > 0 ? "NOT_RECORDED" : "ESTIMATED";
        return new CostComponent("OUTSOURCED", "Outsourced and preparation jobs", estimate,
                jc.jobsWithoutActual() == 0 ? Money.of(jc.actualTotal()) : null, status,
                jc.jobs().size() + " job(s)");
    }

    private CostComponent courier(OrderSummary order, Inputs in, List<String> missing) {
        if (order.deliveryAreaId() == null) {
            return new CostComponent("COURIER", "Courier", null, null, "NOT_APPLICABLE", "No delivery");
        }
        Optional<CourierCost> recorded = Optional.ofNullable(in.courier().get(order.orderId()));
        if (recorded.isPresent()) {
            BigDecimal amount = Money.of(recorded.get().amount());
            return new CostComponent("COURIER", "Courier", amount, amount, "ACTUAL", recorded.get().source());
        }
        BigDecimal deducted = in.transactionsOf(order.orderId()).stream()
                .filter(t -> t.getChannel() == PaymentChannel.COURIER_REMITTANCE && t.getCourierFee() != null)
                .map(PaymentTransaction::getCourierFee).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (deducted.signum() > 0) {
            BigDecimal amount = Money.of(deducted);
            return new CostComponent("COURIER", "Courier", amount, amount, "ACTUAL", "Fee deducted from COD remittance");
        }
        missing.add("Actual courier cost is not recorded yet (Delivery, Module 8).");
        return new CostComponent("COURIER", "Courier", null, null, "NOT_RECORDED",
                !in.courierConnected() ? "Courier records are not connected yet (Module 8)" : "Not recorded yet");
    }

    /** Profit and margin with safe handling of a zero or missing sales value. */
    static Profit profit(BigDecimal salesValue, BigDecimal totalCost) {
        if (salesValue == null) {
            return new Profit(totalCost, null, null);
        }
        BigDecimal profit = Money.of(salesValue.subtract(totalCost));
        return new Profit(totalCost, profit, margin(profit, salesValue));
    }

    /** Profit / sales x 100, 2 decimals HALF_UP; null when sales is zero or negative. */
    public static BigDecimal margin(BigDecimal profit, BigDecimal salesValue) {
        if (profit == null || salesValue == null || salesValue.signum() <= 0) {
            return null;
        }
        return profit.multiply(BigDecimal.valueOf(100)).divide(salesValue, 2, RoundingMode.HALF_UP);
    }
}
