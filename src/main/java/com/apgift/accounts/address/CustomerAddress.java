package com.apgift.accounts.address;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A customer's saved delivery address (table "customer_addresses"). */
@Entity
@Table(name = "customer_addresses")
public class CustomerAddress extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, length = 40)
    private String label;

    @Column(name = "recipient_name", nullable = false, length = 100)
    private String recipientName;

    @Column(name = "recipient_phone", nullable = false, length = 16)
    private String recipientPhone;

    @Column(name = "address_line1", nullable = false, length = 200)
    private String addressLine1;

    @Column(name = "address_line2", length = 200)
    private String addressLine2;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(nullable = false, length = 60)
    private String district;

    @Column(name = "postal_code", length = 10)
    private String postalCode;

    @Column(name = "delivery_notes", length = 300)
    private String deliveryNotes;

    @Column(name = "is_default", nullable = false)
    private boolean defaultAddress;

    protected CustomerAddress() {
    }

    CustomerAddress(Long userId) {
        this.userId = userId;
    }

    void apply(AddressRequest r, String normalizedPhone) {
        this.label = normalizeText(r.label());
        this.recipientName = normalizeText(r.recipientName());
        this.recipientPhone = normalizedPhone;
        this.addressLine1 = normalizeText(r.addressLine1());
        this.addressLine2 = blankToNull(r.addressLine2());
        this.city = normalizeText(r.city());
        this.district = SriLankaDistricts.canonicalize(r.district());
        this.postalCode = blankToNull(r.postalCode());
        this.deliveryNotes = blankToNull(r.deliveryNotes());
    }

    void setDefault(boolean value) {
        this.defaultAddress = value;
    }

    private static String normalizeText(String value) {
        return value.trim().replaceAll("\\s+", " ");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getLabel() {
        return label;
    }

    public String getRecipientName() {
        return recipientName;
    }

    public String getRecipientPhone() {
        return recipientPhone;
    }

    public String getAddressLine1() {
        return addressLine1;
    }

    public String getAddressLine2() {
        return addressLine2;
    }

    public String getCity() {
        return city;
    }

    public String getDistrict() {
        return district;
    }

    public String getPostalCode() {
        return postalCode;
    }

    public String getDeliveryNotes() {
        return deliveryNotes;
    }

    public boolean isDefaultAddress() {
        return defaultAddress;
    }
}
