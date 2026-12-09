package com.apgift.orders.order;

import com.apgift.common.audit.AuditableEntity;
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
import java.util.UUID;

/**
 * One order or custom request. Everything the customer chose is copied in at checkout (contact, recipient, address,
 * delivery area and charge, item prices), so later catalog, address or settings changes never alter it.
 */
@Entity
@Table(name = "orders")
public class CustomerOrder extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, length = 40)
    private String reference;

    @Column(name = "checkout_id", nullable = false, updatable = false)
    private UUID checkoutId;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, updatable = false, length = 20)
    private OrderType orderType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private OrderStatus status;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;
    @Column(name = "customer_name", nullable = false, updatable = false, length = 120)
    private String customerName;
    @Column(name = "customer_phone", nullable = false, updatable = false, length = 30)
    private String customerPhone;
    @Column(name = "customer_email", updatable = false, length = 254)
    private String customerEmail;

    @Column(name = "recipient_is_customer", nullable = false, updatable = false)
    private boolean recipientIsCustomer;
    @Column(name = "recipient_name", nullable = false, updatable = false, length = 120)
    private String recipientName;
    @Column(name = "recipient_phone", nullable = false, updatable = false, length = 30)
    private String recipientPhone;
    @Column(name = "gift_message", updatable = false, length = 250)
    private String giftMessage;

    @Column(name = "address_id", updatable = false)
    private Long addressId;
    @Column(name = "address_line1", nullable = false, updatable = false, length = 200)
    private String addressLine1;
    @Column(name = "address_line2", updatable = false, length = 200)
    private String addressLine2;
    @Column(nullable = false, updatable = false, length = 100)
    private String city;
    @Column(nullable = false, updatable = false, length = 100)
    private String district;
    @Column(name = "postal_code", updatable = false, length = 20)
    private String postalCode;
    @Column(name = "delivery_instructions", updatable = false, length = 500)
    private String deliveryInstructions;

    @Column(name = "delivery_area_id", updatable = false)
    private Long deliveryAreaId;
    @Column(name = "delivery_area_name", updatable = false, length = 120)
    private String deliveryAreaName;
    @Column(name = "delivery_charge", precision = 12, scale = 2, updatable = false)
    private BigDecimal deliveryCharge;
    @Column(name = "requested_delivery_date", nullable = false, updatable = false)
    private LocalDate requestedDeliveryDate;
    @Column(name = "confirmed_delivery_date")
    private LocalDate confirmedDeliveryDate;

    @Column(name = "payment_method", nullable = false, updatable = false, length = 20)
    private String paymentMethod;

    @Column(name = "items_subtotal", precision = 12, scale = 2)
    private BigDecimal itemsSubtotal;
    @Column(name = "known_items_subtotal", precision = 12, scale = 2, updatable = false)
    private BigDecimal knownItemsSubtotal;
    @Column(precision = 12, scale = 2)
    private BigDecimal total;
    @Column(nullable = false, length = 3, updatable = false)
    private String currency = "LKR";

    @Column(name = "quotation_required", nullable = false, updatable = false)
    private boolean quotationRequired;
    @Column(name = "quotation_reference", length = 60)
    private String quotationReference;
    @Column(name = "design_approval_required", nullable = false)
    private boolean designApprovalRequired;
    @Column(name = "stock_reserved", nullable = false)
    private boolean stockReserved;
    @Column(name = "stock_issued", nullable = false)
    private boolean stockIssued;

    @Column(name = "placed_at", nullable = false, updatable = false)
    private Instant placedAt;
    @Column(name = "confirmed_at")
    private Instant confirmedAt;
    @Column(name = "dispatched_at")
    private Instant dispatchedAt;
    @Column(name = "completed_at")
    private Instant completedAt;
    @Column(name = "closed_at")
    private Instant closedAt;
    @Column(name = "closed_reason", length = 500)
    private String closedReason;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = false)
    @OrderBy("lineNumber")
    private List<OrderItem> items = new ArrayList<>();

    protected CustomerOrder() {
    }

    public CustomerOrder(String reference, UUID checkoutId, OrderType orderType, OrderStatus status, long customerId,
            Contact customer, Recipient recipient, AddressSnapshot address, DeliverySnapshot delivery,
            String paymentMethod, Instant placedAt) {
        this.reference = reference;
        this.checkoutId = checkoutId;
        this.orderType = orderType;
        this.status = status;
        this.customerId = customerId;
        this.customerName = customer.name();
        this.customerPhone = customer.phone();
        this.customerEmail = customer.email();
        this.recipientIsCustomer = recipient.isCustomer();
        this.recipientName = recipient.name();
        this.recipientPhone = recipient.phone();
        this.giftMessage = recipient.giftMessage();
        this.addressId = address.addressId();
        this.addressLine1 = address.line1();
        this.addressLine2 = address.line2();
        this.city = address.city();
        this.district = address.district();
        this.postalCode = address.postalCode();
        this.deliveryInstructions = address.instructions();
        this.deliveryAreaId = delivery.areaId();
        this.deliveryAreaName = delivery.areaName();
        this.deliveryCharge = delivery.charge();
        this.requestedDeliveryDate = delivery.requestedDate();
        this.paymentMethod = paymentMethod;
        this.quotationRequired = orderType == OrderType.CUSTOM;
        this.placedAt = placedAt;
    }

    public record Contact(String name, String phone, String email) {
    }

    public record Recipient(boolean isCustomer, String name, String phone, String giftMessage) {
    }

    public record AddressSnapshot(Long addressId, String line1, String line2, String city, String district,
            String postalCode, String instructions) {
    }

    public record DeliverySnapshot(Long areaId, String areaName, BigDecimal charge, LocalDate requestedDate) {
    }

    public void addItem(OrderItem item) {
        item.attachTo(this);
        items.add(item);
        if (item.isDesignRequired()) {
            designApprovalRequired = true;
        }
    }

    public void setTotals(BigDecimal itemsSubtotal, BigDecimal knownItemsSubtotal, BigDecimal total) {
        this.itemsSubtotal = itemsSubtotal;
        this.knownItemsSubtotal = knownItemsSubtotal;
        this.total = total;
    }

    public void confirm(Instant at, LocalDate confirmedDate, BigDecimal confirmedTotal, String quotationReference) {
        this.status = OrderStatus.CONFIRMED;
        this.confirmedAt = at;
        this.confirmedDeliveryDate = confirmedDate;
        this.total = confirmedTotal;
        if (quotationReference != null) {
            this.quotationReference = quotationReference;
        }
    }

    public void moveTo(OrderStatus next, Instant at) {
        this.status = next;
        if (next == OrderStatus.DISPATCHED) {
            dispatchedAt = at;
        } else if (next == OrderStatus.COMPLETED) {
            completedAt = at;
        }
    }

    public void close(OrderStatus closedStatus, Instant at, String reason) {
        this.status = closedStatus;
        this.closedAt = at;
        this.closedReason = reason;
    }

    public void markStockReserved(boolean reserved) {
        this.stockReserved = reserved;
    }

    public void markStockIssued() {
        this.stockIssued = true;
    }

    public Long getId() { return id; }
    public String getReference() { return reference; }
    public UUID getCheckoutId() { return checkoutId; }
    public OrderType getOrderType() { return orderType; }
    public OrderStatus getStatus() { return status; }
    public Long getCustomerId() { return customerId; }
    public String getCustomerName() { return customerName; }
    public String getCustomerPhone() { return customerPhone; }
    public String getCustomerEmail() { return customerEmail; }
    public boolean isRecipientIsCustomer() { return recipientIsCustomer; }
    public String getRecipientName() { return recipientName; }
    public String getRecipientPhone() { return recipientPhone; }
    public String getGiftMessage() { return giftMessage; }
    public Long getAddressId() { return addressId; }
    public String getAddressLine1() { return addressLine1; }
    public String getAddressLine2() { return addressLine2; }
    public String getCity() { return city; }
    public String getDistrict() { return district; }
    public String getPostalCode() { return postalCode; }
    public String getDeliveryInstructions() { return deliveryInstructions; }
    public Long getDeliveryAreaId() { return deliveryAreaId; }
    public String getDeliveryAreaName() { return deliveryAreaName; }
    public BigDecimal getDeliveryCharge() { return deliveryCharge; }
    public LocalDate getRequestedDeliveryDate() { return requestedDeliveryDate; }
    public LocalDate getConfirmedDeliveryDate() { return confirmedDeliveryDate; }
    public String getPaymentMethod() { return paymentMethod; }
    public BigDecimal getItemsSubtotal() { return itemsSubtotal; }
    public BigDecimal getKnownItemsSubtotal() { return knownItemsSubtotal; }
    public BigDecimal getTotal() { return total; }
    public String getCurrency() { return currency; }
    public boolean isQuotationRequired() { return quotationRequired; }
    public String getQuotationReference() { return quotationReference; }
    public boolean isDesignApprovalRequired() { return designApprovalRequired; }
    public boolean isStockReserved() { return stockReserved; }
    public boolean isStockIssued() { return stockIssued; }
    public Instant getPlacedAt() { return placedAt; }
    public Instant getConfirmedAt() { return confirmedAt; }
    public Instant getDispatchedAt() { return dispatchedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getClosedAt() { return closedAt; }
    public String getClosedReason() { return closedReason; }
    public List<OrderItem> getItems() { return items; }
}
