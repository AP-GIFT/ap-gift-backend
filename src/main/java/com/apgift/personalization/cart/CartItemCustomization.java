package com.apgift.personalization.cart;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One personalization value of a cart item (keyed by the catalog's customization field key). */
@Entity
@Table(name = "cart_item_customizations")
public class CartItemCustomization {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cart_item_id", nullable = false, updatable = false)
    private CartItem item;

    @Column(name = "field_key", nullable = false, length = 40)
    private String fieldKey;

    @Column(name = "field_label", nullable = false, length = 80)
    private String fieldLabel;

    @Column(name = "field_type", nullable = false, length = 20)
    private String fieldType;

    @Column(name = "text_value", length = 2000)
    private String textValue;

    @Column(name = "file_id")
    private Long fileId;

    protected CartItemCustomization() {
    }

    CartItemCustomization(CartItem item, String fieldKey, String fieldLabel, String fieldType, String textValue,
            Long fileId) {
        this.item = item;
        this.fieldKey = fieldKey;
        this.fieldLabel = fieldLabel;
        this.fieldType = fieldType;
        this.textValue = textValue;
        this.fileId = fileId;
    }

    void copyFrom(CartItemCustomization other) {
        this.fieldLabel = other.fieldLabel;
        this.fieldType = other.fieldType;
        this.textValue = other.textValue;
        this.fileId = other.fileId;
    }

    public String getFieldKey() {
        return fieldKey;
    }

    public String getFieldLabel() {
        return fieldLabel;
    }

    public String getFieldType() {
        return fieldType;
    }

    public String getTextValue() {
        return textValue;
    }

    public Long getFileId() {
        return fileId;
    }
}
