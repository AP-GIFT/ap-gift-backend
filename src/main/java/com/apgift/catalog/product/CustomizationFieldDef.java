package com.apgift.catalog.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.Arrays;
import java.util.List;

/** Defines one personalisation input for a product. Module 3 collects and validates the customer's values. */
@Entity
@Table(name = "customization_field_defs")
public class CustomizationFieldDef {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false)
    private Product product;

    @Column(name = "field_key", nullable = false, length = 40)
    private String fieldKey;

    @Column(nullable = false, length = 80)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "field_type", nullable = false, length = 20)
    private CustomizationFieldType fieldType;

    @Column(nullable = false)
    private boolean required;

    @Column(name = "max_length")
    private Integer maxLength;

    /** SELECT options, one per line. */
    @Column(length = 1000)
    private String options;

    @Column(name = "help_text", length = 200)
    private String helpText;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    protected CustomizationFieldDef() {
    }

    CustomizationFieldDef(Product product, String fieldKey) {
        this.product = product;
        this.fieldKey = fieldKey;
    }

    void update(String label, CustomizationFieldType fieldType, boolean required, Integer maxLength,
            List<String> options, String helpText, int displayOrder) {
        this.label = label;
        this.fieldType = fieldType;
        this.required = required;
        this.maxLength = maxLength;
        this.options = options == null || options.isEmpty() ? null : String.join("\n", options);
        this.helpText = helpText;
        this.displayOrder = displayOrder;
    }

    public Long getId() {
        return id;
    }

    public String getFieldKey() {
        return fieldKey;
    }

    public String getLabel() {
        return label;
    }

    public CustomizationFieldType getFieldType() {
        return fieldType;
    }

    public boolean isRequired() {
        return required;
    }

    public Integer getMaxLength() {
        return maxLength;
    }

    public List<String> getOptions() {
        return options == null ? List.of() : Arrays.asList(options.split("\n"));
    }

    public String getHelpText() {
        return helpText;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }
}
