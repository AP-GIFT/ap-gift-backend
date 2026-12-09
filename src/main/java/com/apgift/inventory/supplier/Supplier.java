package com.apgift.inventory.supplier;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A supplier the shop buys stock from. Suppliers are deactivated, never deleted. No supplier login exists. */
@Entity
@Table(name = "suppliers")
public class Supplier extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "contact_person", length = 120)
    private String contactPerson;

    @Column(length = 30)
    private String phone;

    @Column(length = 254)
    private String email;

    @Column(length = 300)
    private String address;

    @Column(name = "supplier_type", length = 60)
    private String supplierType;

    @Column(length = 1000)
    private String notes;

    @Column(nullable = false)
    private boolean active = true;

    protected Supplier() {
    }

    public Supplier(String name) {
        this.name = name;
    }

    public void update(String name, String contactPerson, String phone, String email, String address,
            String supplierType, String notes, boolean active) {
        this.name = name;
        this.contactPerson = contactPerson;
        this.phone = phone;
        this.email = email;
        this.address = address;
        this.supplierType = supplierType;
        this.notes = notes;
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getContactPerson() {
        return contactPerson;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public String getAddress() {
        return address;
    }

    public String getSupplierType() {
        return supplierType;
    }

    public String getNotes() {
        return notes;
    }

    public boolean isActive() {
        return active;
    }
}
