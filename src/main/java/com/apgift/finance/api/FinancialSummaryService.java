package com.apgift.finance.api;

import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.Money;
import com.apgift.finance.api.OrderCostingService.OrderCosting;
import com.apgift.finance.expense.ExpenseService;
import com.apgift.finance.expense.ExpenseService.ExpenseTotals;
import com.apgift.finance.payable.PayablePayment;
import com.apgift.finance.payable.PayableService;
import com.apgift.finance.payable.PayableService.Payable;
import com.apgift.finance.payable.PayeeType;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.finance.payment.PaymentObligation;
import com.apgift.finance.payment.PaymentObligationRepository;
import com.apgift.finance.payment.PaymentProofRepository;
import com.apgift.finance.payment.PaymentTransaction;
import com.apgift.finance.payment.PaymentTransactionRepository;
import com.apgift.finance.payment.ProofStatus;
import com.apgift.finance.payment.TransactionKind;
import com.apgift.inventory.api.InventoryCostService;
import com.apgift.inventory.api.InventoryCostService.PurchaseCost;
import com.apgift.inventory.purchase.ReceivingStatus;
import com.apgift.orders.api.OrderQueryService;
import com.apgift.quotations.api.OutsourcedCostService;
import com.apgift.quotations.api.QuotationContracts.JobCost;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reusable financial summaries for the owner finance screen, the Module 2 dashboard and Module 8 reports. Date ranges
 * are inclusive business dates (Asia/Colombo). Figures are read from the owning modules; nothing is double counted:
 * supplier purchases and outsourced job costs are not expenses, and order-linked expenses are reported separately from
 * general operating expenses.
 */
@Service
public class FinancialSummaryService {

    static final int MAX_RANGE_DAYS = 366;

    private final PaymentObligationRepository obligations;
    private final PaymentTransactionRepository transactions;
    private final PaymentProofRepository proofs;
    private final PayableService payables;
    private final ExpenseService expenses;
    private final InventoryCostService inventory;
    private final OutsourcedCostService jobs;
    private final OrderCostingService costing;
    private final OrderQueryService orders;
    private final BusinessTime time;

    public FinancialSummaryService(PaymentObligationRepository obligations, PaymentTransactionRepository transactions,
            PaymentProofRepository proofs, PayableService payables, ExpenseService expenses,
            InventoryCostService inventory, OutsourcedCostService jobs, OrderCostingService costing,
            OrderQueryService orders, BusinessTime time) {
        this.obligations = obligations;
        this.transactions = transactions;
        this.proofs = proofs;
        this.payables = payables;
        this.expenses = expenses;
        this.inventory = inventory;
        this.jobs = jobs;
        this.costing = costing;
        this.orders = orders;
        this.time = time;
    }

    /** Sales are orders confirmed in the range (their payment obligation was created), cancelled ones excluded. */
    public record CustomerFigures(long confirmedOrders, BigDecimal confirmedSales, BigDecimal paymentsReceived,
            BigDecimal refundsPaid, BigDecimal netReceived, BigDecimal outstandingNow, long awaitingVerification) {
    }

    public record PayableFigures(BigDecimal incurred, BigDecimal paid, BigDecimal outstandingNow) {
    }

    /** Totals over orders confirmed in the range. Actual figures only cover orders whose costing is complete. */
    public record OrderProfitFigures(long orders, BigDecimal salesValue, BigDecimal estimatedCost,
            BigDecimal estimatedProfit, BigDecimal estimatedMarginPercent, long completeOrders,
            BigDecimal completeSalesValue, BigDecimal actualCost, BigDecimal actualProfit,
            BigDecimal actualMarginPercent, long incompleteOrders) {
    }

    /** Money in and out in the range (cash view). This is not profit. */
    public record CashFigures(BigDecimal moneyIn, BigDecimal moneyOut, BigDecimal net) {
    }

    public record DailyFigure(LocalDate date, BigDecimal sales, BigDecimal received) {
    }

    public record FinancialSummary(LocalDate from, LocalDate to, String currency, CustomerFigures customers,
            PayableFigures suppliers, PayableFigures serviceProviders, ExpenseTotals expenses,
            OrderProfitFigures orderProfit, CashFigures cash, List<DailyFigure> daily, List<String> notes) {
    }

    @Transactional(readOnly = true)
    public FinancialSummary summary(LocalDate from, LocalDate to) {
        OwnerGuard.requireOwner();
        return compute(from, to, true);
    }

    /** Customer side only (no order costing), for the dashboard. */
    @Transactional(readOnly = true)
    public FinancialSummary customerSummary(LocalDate from, LocalDate to) {
        return compute(from, to, false);
    }

    FinancialSummary compute(LocalDate requestedFrom, LocalDate requestedTo, boolean full) {
        LocalDate to = requestedTo == null ? time.today() : requestedTo;
        LocalDate from = requestedFrom == null ? to.withDayOfMonth(1) : requestedFrom;
        if (from.isAfter(to)) {
            throw new BusinessRuleException("INVALID_DATE_RANGE", "The start date must be on or before the end date.");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            throw new BusinessRuleException("DATE_RANGE_TOO_LONG", "Choose a range of at most one year.");
        }
        var zone = time.zone();
        List<PaymentObligation> confirmed = obligations.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant()).stream()
                .filter(o -> o.getStatus() != PaymentStatus.CANCELLED).toList();
        BigDecimal sales = sum(confirmed.stream().map(PaymentObligation::getAmountDue).toList());
        List<PaymentTransaction> moves = transactions.findByReceivedOnBetween(from, to);
        BigDecimal received = sum(moves.stream().filter(t -> t.getKind() == TransactionKind.PAYMENT)
                .map(PaymentTransaction::getAmount).toList());
        BigDecimal refunded = sum(moves.stream().filter(t -> t.getKind() == TransactionKind.REFUND)
                .map(PaymentTransaction::getAmount).toList());
        List<PaymentObligation> open = obligations.findByStatusNot(PaymentStatus.CANCELLED);
        Map<Long, List<PaymentTransaction>> ledger = open.isEmpty() ? Map.of()
                : transactions.findByObligationIdIn(open.stream().map(PaymentObligation::getId).toList()).stream()
                        .collect(Collectors.groupingBy(PaymentTransaction::getObligationId));
        BigDecimal outstanding = sum(open.stream().map(o -> OutstandingBalance.outstanding(o.getAmountDue(),
                OutstandingBalance.netPaid(ledger.getOrDefault(o.getId(), List.of())))).toList());
        CustomerFigures customers = new CustomerFigures(confirmed.size(), sales, received, refunded,
                Money.of(received.subtract(refunded)), outstanding, proofs.countByStatus(ProofStatus.SUBMITTED));

        Map<LocalDate, BigDecimal[]> days = new TreeMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            days.put(d, new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
        }
        confirmed.forEach(o -> days.get(o.getCreatedAt().atZone(zone).toLocalDate())[0] =
                days.get(o.getCreatedAt().atZone(zone).toLocalDate())[0].add(o.getAmountDue()));
        moves.forEach(t -> {
            BigDecimal[] day = days.get(t.getReceivedOn());
            day[1] = t.getKind() == TransactionKind.REFUND ? day[1].subtract(t.getAmount()) : day[1].add(t.getAmount());
        });
        List<DailyFigure> daily = days.entrySet().stream()
                .map(e -> new DailyFigure(e.getKey(), Money.of(e.getValue()[0]), Money.of(e.getValue()[1]))).toList();
        if (!full) {
            return new FinancialSummary(from, to, Money.CURRENCY, customers, null, null, null, null, null, daily,
                    List.of());
        }

        List<PayablePayment> payouts = payables.paymentsBetween(from, to);
        BigDecimal supplierPaid = sum(payouts.stream().filter(p -> p.getPayeeType() == PayeeType.SUPPLIER)
                .map(PayablePayment::getAmount).toList());
        BigDecimal providerPaid = sum(payouts.stream().filter(p -> p.getPayeeType() == PayeeType.SERVICE_PROVIDER)
                .map(PayablePayment::getAmount).toList());
        BigDecimal purchases = sum(inventory.purchaseCosts(from, to).stream()
                .filter(p -> p.receivingStatus() != ReceivingStatus.CANCELLED && p.totalCost() != null)
                .map(PurchaseCost::totalCost).toList());
        BigDecimal jobCosts = sum(jobs.actualCostsRecordedBetween(from.atStartOfDay(zone).toInstant(),
                to.plusDays(1).atStartOfDay(zone).toInstant()).stream().map(JobCost::actualCost).toList());
        PayableFigures suppliers = new PayableFigures(purchases, supplierPaid,
                sum(payables.allSupplierPayables().stream().map(Payable::outstanding).toList()));
        PayableFigures providers = new PayableFigures(jobCosts, providerPaid,
                sum(payables.allProviderPayables().stream().map(Payable::outstanding).toList()));
        ExpenseTotals expenseTotals = expenses.totalsBetween(from, to);

        OrderProfitFigures profit = orderProfit(confirmed.stream().map(PaymentObligation::getOrderId).toList());
        BigDecimal moneyOut = Money.of(supplierPaid.add(providerPaid).add(expenseTotals.total()).add(refunded));
        CashFigures cash = new CashFigures(received, moneyOut, Money.of(received.subtract(moneyOut)));
        List<String> notes = new ArrayList<>();
        notes.add("Sales are orders confirmed in the period (authoritative order totals from Orders).");
        notes.add("Order profit covers direct order costs only and is not business net profit.");
        notes.add("Supplier purchases and outsourced job costs are paid under Payments and are never counted as"
                + " expenses; order-linked expenses are direct order costs and are shown separately.");
        if (profit.incompleteOrders() > 0) {
            notes.add(profit.incompleteOrders() + " order(s) have incomplete actual costing (for example courier"
                    + " cost not recorded yet); their actual profit is not included.");
        }
        return new FinancialSummary(from, to, Money.CURRENCY, customers, suppliers, providers, expenseTotals, profit,
                cash, daily, notes);
    }

    private OrderProfitFigures orderProfit(Collection<Long> orderIds) {
        long count = 0;
        long complete = 0;
        BigDecimal sales = BigDecimal.ZERO;
        BigDecimal estCost = BigDecimal.ZERO;
        BigDecimal completeSales = BigDecimal.ZERO;
        BigDecimal actCost = BigDecimal.ZERO;
        for (Long id : orderIds) {
            var order = orders.findById(id);
            if (order.isEmpty()) {
                continue;
            }
            OrderCosting c = costing.costing(order.get());
            if (c.sales() == null) {
                continue;
            }
            count++;
            sales = sales.add(c.sales().salesValue());
            estCost = estCost.add(c.estimated().totalCost());
            if (c.actualComplete()) {
                complete++;
                completeSales = completeSales.add(c.sales().salesValue());
                actCost = actCost.add(c.actual().totalCost());
            }
        }
        BigDecimal estProfit = Money.of(sales.subtract(estCost));
        BigDecimal actProfit = Money.of(completeSales.subtract(actCost));
        return new OrderProfitFigures(count, Money.of(sales), Money.of(estCost), estProfit,
                OrderCostingService.margin(estProfit, sales), complete, Money.of(completeSales), Money.of(actCost),
                complete == 0 ? null : actProfit, complete == 0 ? null : OrderCostingService.margin(actProfit,
                        completeSales), count - complete);
    }

    private static BigDecimal sum(List<BigDecimal> values) {
        return Money.of(values.stream().filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add));
    }
}
