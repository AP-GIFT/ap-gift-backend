package com.apgift.accounts.user;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A customer or owner account (table "users"). Never returned from controllers directly. */
@Entity
@Table(name = "users")
public class User extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    /** Normalized: trimmed, lower case. */
    @Column(nullable = false, length = 254)
    private String email;

    /** Normalized: +94XXXXXXXXX. */
    @Column(nullable = false, length = 16)
    private String phone;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status = AccountStatus.ACTIVE;

    @Column(name = "phone_verified", nullable = false)
    private boolean phoneVerified;

    protected User() {
    }

    public User(String fullName, String email, String phone, String passwordHash, UserRole role) {
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    public void changeFullName(String fullName) {
        this.fullName = fullName;
    }

    public void changeEmail(String normalizedEmail) {
        this.email = normalizedEmail;
    }

    /** A new phone number must be verified again. */
    public void changePhone(String normalizedPhone) {
        if (!normalizedPhone.equals(this.phone)) {
            this.phone = normalizedPhone;
            this.phoneVerified = false;
        }
    }

    public void changePasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public void markPhoneVerified() {
        this.phoneVerified = true;
    }

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    public Long getId() {
        return id;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public UserRole getRole() {
        return role;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public boolean isPhoneVerified() {
        return phoneVerified;
    }
}
