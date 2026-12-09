package com.apgift.accounts.settings;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The single business profile row (table "business_settings", id = 1). */
@Entity
@Table(name = "business_settings")
public class BusinessSettings extends AuditableEntity {

    static final short SINGLETON_ID = 1;

    @Id
    private Short id;

    @Column(name = "business_name", nullable = false, length = 120)
    private String businessName;

    @Column(length = 500)
    private String description;

    @Column(name = "shop_address", nullable = false, length = 300)
    private String shopAddress;

    @Column(name = "contact_phone", length = 16)
    private String contactPhone;

    @Column(name = "whatsapp_number", length = 16)
    private String whatsappNumber;

    @Column(length = 254)
    private String email;

    @Column(name = "facebook_url", length = 300)
    private String facebookUrl;

    @Column(name = "instagram_url", length = 300)
    private String instagramUrl;

    @Column(name = "opening_hours", length = 300)
    private String openingHours;

    @Column(name = "logo_file_id")
    private Long logoFileId;

    protected BusinessSettings() {
    }

    void update(String businessName, String description, String shopAddress, String contactPhone,
            String whatsappNumber, String email, String facebookUrl, String instagramUrl, String openingHours) {
        this.businessName = businessName;
        this.description = description;
        this.shopAddress = shopAddress;
        this.contactPhone = contactPhone;
        this.whatsappNumber = whatsappNumber;
        this.email = email;
        this.facebookUrl = facebookUrl;
        this.instagramUrl = instagramUrl;
        this.openingHours = openingHours;
    }

    void setLogoFileId(Long logoFileId) {
        this.logoFileId = logoFileId;
    }

    public String getBusinessName() {
        return businessName;
    }

    public String getDescription() {
        return description;
    }

    public String getShopAddress() {
        return shopAddress;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public String getWhatsappNumber() {
        return whatsappNumber;
    }

    public String getEmail() {
        return email;
    }

    public String getFacebookUrl() {
        return facebookUrl;
    }

    public String getInstagramUrl() {
        return instagramUrl;
    }

    public String getOpeningHours() {
        return openingHours;
    }

    public Long getLogoFileId() {
        return logoFileId;
    }
}
