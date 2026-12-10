package com.apgift.quotations.provider;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** External printing, cake or other service provider. Deactivated, never deleted (jobs keep their history). */
@Entity
@Table(name = "service_providers")
public class ServiceProvider extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 120)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(name = "service_type", nullable = false, length = 40)
    private ServiceType serviceType;
    @Column(name = "contact_person", length = 120)
    private String contactPerson;
    @Column(length = 30)
    private String phone;
    @Column(length = 254)
    private String email;
    @Column(length = 300)
    private String address;
    @Column(name = "default_lead_days", nullable = false)
    private int defaultLeadDays;
    @Column(length = 1000)
    private String notes;
    @Column(nullable = false)
    private boolean active = true;

    protected ServiceProvider() {
    }

    public ServiceProvider(String name, ServiceType serviceType) {
        this.name = name;
        this.serviceType = serviceType;
    }

    public void update(String name, ServiceType serviceType, String contactPerson, String phone, String email,
            String address, int defaultLeadDays, String notes, boolean active) {
        this.name = name;
        this.serviceType = serviceType;
        this.contactPerson = contactPerson;
        this.phone = phone;
        this.email = email;
        this.address = address;
        this.defaultLeadDays = defaultLeadDays;
        this.notes = notes;
        this.active = active;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public ServiceType getServiceType() { return serviceType; }
    public String getContactPerson() { return contactPerson; }
    public String getPhone() { return phone; }
    public String getEmail() { return email; }
    public String getAddress() { return address; }
    public int getDefaultLeadDays() { return defaultLeadDays; }
    public String getNotes() { return notes; }
    public boolean isActive() { return active; }
}
