package com.apgift.delivery.courier;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A courier service the owner hands parcels to. Deactivated, never deleted, so delivery history stays valid. */
@Entity
@Table(name = "delivery_couriers")
public class Courier extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "contact_phone", length = 20)
    private String contactPhone;

    @Column(name = "tracking_url", length = 300)
    private String trackingUrl;

    @Column(length = 300)
    private String notes;

    @Column(nullable = false)
    private boolean active = true;

    protected Courier() {
    }

    public Courier(String name) {
        this.name = name;
    }

    public void update(String name, String contactPhone, String trackingUrl, String notes, boolean active) {
        this.name = name;
        this.contactPhone = contactPhone;
        this.trackingUrl = trackingUrl;
        this.notes = notes;
        this.active = active;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getContactPhone() { return contactPhone; }
    public String getTrackingUrl() { return trackingUrl; }
    public String getNotes() { return notes; }
    public boolean isActive() { return active; }
}
