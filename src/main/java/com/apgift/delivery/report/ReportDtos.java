package com.apgift.delivery.report;

import com.apgift.finance.api.FinancialSummaryService.DailyFigure;
import com.apgift.finance.api.FinancialSummaryService.FinancialSummary;
import com.apgift.inventory.api.InventoryQueryService.MovementTotal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** A13 report payloads. Money is a JSON string (LKR); unknown figures are null, never zero. */
public final class ReportDtos {

    private ReportDtos() {
    }

    /** reconciled: this report's own total matches Module 7's figure for the same period. */
    public record Reconciliation(String check, BigDecimal reportValue, BigDecimal financeValue, boolean reconciled) {
    }

    public record Bucket(String key, String label, long count, BigDecimal amount) {
    }

    public record ProductSales(Long productId, String name, long quantity, BigDecimal itemValue) {
    }

    /**
     * Sales are orders confirmed in the period (Asia/Colombo dates), cancelled ones excluded, valued at the
     * authoritative Module 4 order total. Item values exclude delivery charges.
     */
    public record SalesReport(LocalDate from, LocalDate to, String currency, long confirmedOrders,
            long cancelledOrders, BigDecimal sales, BigDecimal deliveryCharges, BigDecimal averageOrderValue,
            BigDecimal paymentsReceived, BigDecimal refundsPaid, BigDecimal netReceived,
            BigDecimal outstandingForPeriodOrders, List<Bucket> byOrderType, List<Bucket> byOrderStatus,
            List<Bucket> byPaymentStatus, List<Bucket> byCategory, List<ProductSales> topProducts,
            List<DailyFigure> daily, Reconciliation reconciliation, List<String> notes) {
    }

    public record StockLine(Long variantId, String productName, String variantLabel, String sku,
            String categoryName, int onHand, int reserved, int available, int lowStockThreshold, String stockStatus,
            BigDecimal averageUnitCost, BigDecimal stockValue) {
    }

    public record InventoryReport(LocalDate from, LocalDate to, String currency, long trackedProducts,
            long trackedVariants, long availableUnits, long reservedUnits, long lowStockVariants,
            long outOfStockVariants, BigDecimal stockValue, long variantsWithoutCost, long purchasesInPeriod,
            BigDecimal purchaseValueInPeriod, long pendingReceipts, BigDecimal outstandingSupplierPayments,
            List<MovementTotal> movements, List<StockLine> attention, List<String> notes) {
    }

    /** A labelled headline figure so sales, cash received, balances, expenses and order profit stay distinct. */
    public record Figure(String key, String label, BigDecimal amount, String basis) {
    }

    public record FinancialReport(LocalDate from, LocalDate to, String currency, List<Figure> figures,
            FinancialSummary summary) {
    }

    public record OrderProfitRow(String orderReference, String orderType, String orderStatus, LocalDate confirmedOn,
            BigDecimal salesValue, BigDecimal estimatedCost, BigDecimal estimatedProfit,
            BigDecimal estimatedMarginPercent, BigDecimal actualCost, BigDecimal actualProfit,
            BigDecimal actualMarginPercent, boolean actualComplete, Map<String, String> componentStatus,
            List<String> missing) {
    }

    public record OrderProfitReport(LocalDate from, LocalDate to, String currency, long orders, BigDecimal salesValue,
            BigDecimal estimatedCost, BigDecimal estimatedProfit, BigDecimal estimatedMarginPercent,
            long completeOrders, BigDecimal actualProfit, BigDecimal actualMarginPercent, long incompleteOrders,
            List<OrderProfitRow> rows, Reconciliation reconciliation, List<String> notes) {
    }
}
