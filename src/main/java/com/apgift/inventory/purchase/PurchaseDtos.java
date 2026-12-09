package com.apgift.inventory.purchase;

import com.apgift.inventory.integration.SupplierPaymentInfoProvider.PurchasePayment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class PurchaseDtos {

    private PurchaseDtos() {
    }

    public record ItemRequest(
            @NotNull Long variantId,
            @NotNull @Min(1) @Max(100000) Integer quantity,
            @NotNull @DecimalMin("0.00") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2)
            BigDecimal unitCost) {
    }

    public record PurchaseRequest(
            @NotNull Long supplierId,
            @NotNull LocalDate purchaseDate,
            LocalDate expectedDate,
            @Size(max = 60) String supplierInvoiceNo,
            @Size(max = 1000) String notes,
            @NotEmpty @Size(max = 50) List<@Valid @NotNull ItemRequest> items,
            Long version) {
    }

    public record CancelRequest(@Size(max = 300) String reason, @NotNull Long version) {
    }

    public record ReceiptLineRequest(
            @NotNull Long purchaseItemId,
            @Min(0) @Max(100000) int acceptedQuantity,
            @Min(0) @Max(100000) int damagedQuantity,
            @Min(0) @Max(100000) int missingQuantity) {
    }

    /** receiptKey may also come in the Idempotency-Key header; one key can be used once per purchase. */
    public record ReceiptRequest(
            @Size(max = 80) String receiptKey,
            LocalDate receivedDate,
            @Size(max = 500) String notes,
            @NotEmpty @Size(max = 50) List<@Valid @NotNull ReceiptLineRequest> lines) {
    }

    /**
     * @param payment null while Module 7 (finance) is not connected
     */
    public record PurchaseRow(Long id, String reference, Long supplierId, String supplierName, LocalDate purchaseDate,
            int itemCount, int orderedUnits, BigDecimal totalCost, ReceivingStatus receivingStatus,
            PurchasePayment payment) {
    }

    public record ItemView(Long id, Long variantId, Long productId, String productName, String variantLabel,
            String sku, int orderedQuantity, BigDecimal unitCost, BigDecimal lineTotal, int acceptedQuantity,
            int damagedQuantity, int missingQuantity, int remainingQuantity) {
    }

    public record ReceiptLineView(Long purchaseItemId, Long variantId, int acceptedQuantity, int damagedQuantity,
            int missingQuantity, BigDecimal unitCost) {
    }

    public record ReceiptView(Long id, String receiptKey, LocalDate receivedDate, String notes, Instant createdAt,
            String createdBy, List<ReceiptLineView> lines) {
    }

    public record PurchaseDetail(Long id, String reference, Long supplierId, String supplierName,
            boolean supplierActive, LocalDate purchaseDate, LocalDate expectedDate, String supplierInvoiceNo,
            String notes, ReceivingStatus receivingStatus, BigDecimal totalCost, int orderedUnits,
            int acceptedUnits, int damagedUnits, int missingUnits, List<ItemView> items, List<ReceiptView> receipts,
            PurchasePayment payment, boolean financeConnected, Instant cancelledAt, String cancelReason,
            Instant createdAt, String createdBy, long version) {
    }

    /**
     * @param outstandingSupplierPayments from Module 7; null while finance is not connected
     */
    public record PurchaseSummary(long totalPurchases, BigDecimal purchaseValue, long pendingReceipts,
            BigDecimal outstandingSupplierPayments, boolean financeConnected) {
    }
}
