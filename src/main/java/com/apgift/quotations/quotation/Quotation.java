package com.apgift.quotations.quotation;

import com.apgift.common.audit.AuditableEntity;
import com.apgift.common.exception.ConflictException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * One version of the quotation for a custom request (Module 4 order). Versions are numbered per order from 1. A draft
 * is edited freely; sending freezes it. Any revised price, product or delivery term goes into a new version.
 */
@Entity
@Table(name = "quotations")
public class Quotation extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, updatable = false, length = 60)
    private String reference;
    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;
    @Column(name = "order_reference", nullable = false, updatable = false, length = 40)
    private String orderReference;
    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;
    @Column(name = "version_number", nullable = false, updatable = false)
    private int versionNumber;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private QuotationStatus status = QuotationStatus.DRAFT;
    @Column(name = "items_subtotal", nullable = false, precision = 12, scale = 2)
    private BigDecimal itemsSubtotal = BigDecimal.ZERO.setScale(2);
    @Column(name = "charges_total", nullable = false, precision = 12, scale = 2)
    private BigDecimal chargesTotal = BigDecimal.ZERO.setScale(2);
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total = BigDecimal.ZERO.setScale(2);
    @Column(nullable = false, length = 3)
    private String currency = "LKR";
    @Column(name = "proposed_delivery_date")
    private LocalDate proposedDeliveryDate;
    @Column(name = "extra_preparation_days", nullable = false)
    private int extraPreparationDays;
    @Column(name = "valid_until")
    private LocalDate validUntil;
    @Column(name = "owner_message", length = 1000)
    private String ownerMessage;
    @Column(name = "based_on_version", updatable = false)
    private Integer basedOnVersion;
    @Column(name = "sent_at")
    private Instant sentAt;
    @Column(name = "sent_by")
    private Long sentBy;
    @Column(name = "decided_at")
    private Instant decidedAt;

    @OneToMany(mappedBy = "quotation", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNumber")
    private List<QuotationItem> items = new ArrayList<>();

    @OneToMany(mappedBy = "quotation", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<QuotationCharge> charges = new ArrayList<>();

    protected Quotation() {
    }

    public Quotation(long orderId, String orderReference, long customerId, int versionNumber,
            Integer basedOnVersion) {
        this.orderId = orderId;
        this.orderReference = orderReference;
        this.customerId = customerId;
        this.versionNumber = versionNumber;
        this.basedOnVersion = basedOnVersion;
        this.reference = orderReference + "-Q" + versionNumber;
    }

    /** First step of a draft replacement: removes the old lines (flush before {@link #fillDraft}). */
    public void clearDraft() {
        requireDraft();
        items.clear();
        charges.clear();
    }

    /** Second step: sets the new lines and terms and recalculates totals. */
    public void fillDraft(List<QuotationItem> newItems, List<QuotationCharge> newCharges,
            LocalDate proposedDeliveryDate, int extraPreparationDays, String ownerMessage) {
        requireDraft();
        newItems.forEach(i -> {
            i.attach(this);
            items.add(i);
        });
        newCharges.forEach(c -> {
            c.attach(this);
            charges.add(c);
        });
        this.proposedDeliveryDate = proposedDeliveryDate;
        this.extraPreparationDays = extraPreparationDays;
        this.ownerMessage = ownerMessage;
        recalculate();
    }

    private void recalculate() {
        itemsSubtotal = items.stream().map(QuotationItem::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2);
        chargesTotal = charges.stream().map(QuotationCharge::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2);
        total = itemsSubtotal.add(chargesTotal).setScale(2);
    }

    public void markSent(Instant now, LocalDate validUntil, long ownerId) {
        requireDraft();
        this.status = QuotationStatus.SENT;
        this.sentAt = now;
        this.sentBy = ownerId;
        this.validUntil = validUntil;
    }

    /** Records the outcome of a sent version (decision, supersession or withdrawal). */
    public void close(QuotationStatus outcome, Instant now) {
        if (status != QuotationStatus.SENT && !(status == QuotationStatus.DRAFT
                && outcome == QuotationStatus.WITHDRAWN)) {
            throw new ConflictException("QUOTATION_ALREADY_CLOSED", "This quotation version is already closed.");
        }
        this.status = outcome;
        this.decidedAt = now;
    }

    public boolean isExpired(LocalDate today) {
        return status == QuotationStatus.SENT && validUntil != null && today.isAfter(validUntil);
    }

    private void requireDraft() {
        if (status != QuotationStatus.DRAFT) {
            throw new ConflictException("QUOTATION_NOT_DRAFT",
                    "Only draft quotations can be changed. Create a new version to revise the quotation.");
        }
    }

    public BigDecimal deliveryCharge() {
        return charges.stream().filter(c -> c.getChargeType() == ChargeType.DELIVERY)
                .map(QuotationCharge::getAmount).findFirst().orElse(null);
    }

    public Long getId() { return id; }
    public String getReference() { return reference; }
    public Long getOrderId() { return orderId; }
    public String getOrderReference() { return orderReference; }
    public Long getCustomerId() { return customerId; }
    public int getVersionNumber() { return versionNumber; }
    public QuotationStatus getStatus() { return status; }
    public BigDecimal getItemsSubtotal() { return itemsSubtotal; }
    public BigDecimal getChargesTotal() { return chargesTotal; }
    public BigDecimal getTotal() { return total; }
    public String getCurrency() { return currency; }
    public LocalDate getProposedDeliveryDate() { return proposedDeliveryDate; }
    public int getExtraPreparationDays() { return extraPreparationDays; }
    public LocalDate getValidUntil() { return validUntil; }
    public String getOwnerMessage() { return ownerMessage; }
    public Integer getBasedOnVersion() { return basedOnVersion; }
    public Instant getSentAt() { return sentAt; }
    public Long getSentBy() { return sentBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public List<QuotationItem> getItems() { return items; }
    public List<QuotationCharge> getCharges() { return charges; }
}
