package com.apgift.catalog.dashboard;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Typed dashboard payloads. Money is BigDecimal (JSON string); unknown values are null, never zero. */
public final class DashboardData {

    private DashboardData() {
    }

    public enum SectionStatus {
        /** Data came from the owning module. */
        AVAILABLE,
        /** The owning module is not implemented or connected yet. */
        UNAVAILABLE,
        /** The owning module failed while answering; details are in the server log. */
        ERROR
    }

    /** One dashboard block with its source module, so the UI can explain missing data. */
    public record Section<T>(SectionStatus status, String sourceModule, String message, T data) {

        static <T> Section<T> available(String source, T data) {
            return new Section<>(SectionStatus.AVAILABLE, source, null, data);
        }

        static <T> Section<T> unavailable(String source, String message) {
            return new Section<>(SectionStatus.UNAVAILABLE, source, message, null);
        }

        static <T> Section<T> error(String source) {
            return new Section<>(SectionStatus.ERROR, source, "This information could not be loaded right now.",
                    null);
        }
    }

    public record DashboardResponse(LocalDate from, LocalDate to, Instant generatedAt, Section<CatalogSummary> catalog,
            Section<OrderSummary> orders, Section<FinanceSummary> finance, Section<DeliverySummary> deliveries,
            Section<InventorySummary> inventory, Section<QuotationSummary> quotations,
            Section<DesignApprovalSummary> designApprovals) {
    }

    /** Catalog figures (Module 2). outOfStockProducts is null while inventory (Module 6) is not connected. */
    public record CatalogSummary(long totalProducts, long activeProducts, long inactiveProducts, long archivedProducts,
            long quotationRequiredProducts, long personalisableProducts, long activeCategories,
            Long outOfStockProducts, boolean stockDataAvailable) {
    }

    public record RecentOrder(String orderReference, String customerName, String orderType, String itemSummary,
            BigDecimal total, String orderStatus, String paymentStatus, Instant placedAt) {
    }

    public record OrderSummary(long totalOrders, long ordersInRange, List<RecentOrder> recentOrders) {
    }

    public record DailySales(LocalDate date, BigDecimal amount) {
    }

    public record FinanceSummary(BigDecimal salesRevenue, BigDecimal outstandingPayments,
            long paymentsAwaitingVerification, List<DailySales> dailySales) {
    }

    public record UpcomingDelivery(String orderReference, LocalDate deliveryDate, String status) {
    }

    public record DeliverySummary(long upcomingCount, List<UpcomingDelivery> upcoming) {
    }

    public record LowStockItem(Long productId, Long variantId, String productName, String variantLabel,
            int availableQuantity, int threshold) {
    }

    public record InventorySummary(long lowStockCount, List<LowStockItem> items) {
    }

    public record QuotationSummary(long customRequestsAwaitingReview, long overdueOutsourcedJobs) {
    }

    public record DesignApprovalSummary(long pendingDesignApprovals) {
    }
}
