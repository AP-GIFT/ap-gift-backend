package com.apgift.orders.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

/** A customization or gift box personalization value, copied at submission. Files stay PRIVATE. */
@Entity
@Table(name = "order_item_customizations")
public class OrderItemCustomization {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_item_id", nullable = false, updatable = false)
    private OrderItem item;
    @Column(nullable = false, updatable = false)
    private int position;
    @Column(name = "field_key", nullable = false, updatable = false, length = 60)
    private String fieldKey;
    @Column(nullable = false, updatable = false, length = 120)
    private String label;
    @Column(name = "field_type", nullable = false, updatable = false, length = 30)
    private String fieldType;
    @Column(updatable = false, length = 2000)
    private String value;
    @Column(name = "file_id", updatable = false)
    private UUID fileId;
    @Column(name = "file_name", updatable = false, length = 255)
    private String fileName;

    protected OrderItemCustomization() {
    }

    public OrderItemCustomization(String fieldKey, String label, String fieldType, String value, UUID fileId,
            String fileName) {
        this.fieldKey = fieldKey;
        this.label = label;
        this.fieldType = fieldType;
        this.value = value;
        this.fileId = fileId;
        this.fileName = fileName;
    }

    void attachTo(OrderItem item, int position) {
        this.item = item;
        this.position = position;
    }

    public String getFieldKey() { return fieldKey; }
    public String getLabel() { return label; }
    public String getFieldType() { return fieldType; }
    public String getValue() { return value; }
    public UUID getFileId() { return fileId; }
    public String getFileName() { return fileName; }
}
