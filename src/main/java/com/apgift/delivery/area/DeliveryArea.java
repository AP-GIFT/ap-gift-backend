package com.apgift.delivery.area;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/**
 * An owner-approved delivery destination with its configured charge. {@code town} null means the whole district.
 * Areas are deactivated, never deleted, so historic orders keep a valid reference.
 */
@Entity
@Table(name = "delivery_areas")
public class DeliveryArea extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 60)
    private String district;

    @Column(length = 80)
    private String town;

    @Column(name = "delivery_charge", nullable = false, precision = 12, scale = 2)
    private BigDecimal deliveryCharge;

    @Column(name = "cake_delivery_allowed", nullable = false)
    private boolean cakeDeliveryAllowed;

    @Column(name = "extra_lead_working_days", nullable = false)
    private int extraLeadWorkingDays;

    @Column(nullable = false)
    private boolean active = true;

    @Column(length = 300)
    private String notes;

    @Column(name = "dev_fixture", nullable = false)
    private boolean devFixture;

    protected DeliveryArea() {
    }

    public DeliveryArea(boolean devFixture) {
        this.devFixture = devFixture;
    }

    public void update(String name, String district, String town, BigDecimal deliveryCharge,
            boolean cakeDeliveryAllowed, int extraLeadWorkingDays, boolean active, String notes) {
        this.name = name;
        this.district = district;
        this.town = town;
        this.deliveryCharge = deliveryCharge;
        this.cakeDeliveryAllowed = cakeDeliveryAllowed;
        this.extraLeadWorkingDays = extraLeadWorkingDays;
        this.active = active;
        this.notes = notes;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDistrict() {
        return district;
    }

    public String getTown() {
        return town;
    }

    public BigDecimal getDeliveryCharge() {
        return deliveryCharge;
    }

    public boolean isCakeDeliveryAllowed() {
        return cakeDeliveryAllowed;
    }

    public int getExtraLeadWorkingDays() {
        return extraLeadWorkingDays;
    }

    public boolean isActive() {
        return active;
    }

    public String getNotes() {
        return notes;
    }

    public boolean isDevFixture() {
        return devFixture;
    }
}
