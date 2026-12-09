package com.apgift.personalization.cart;

import com.apgift.catalog.api.CatalogLookupService.CustomizationFieldSnapshot;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.util.BusinessTime;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Validates a customer's personalization values against the product's customization fields (defined by the owner
 * in the catalog): unknown keys, required fields, length, select options, numbers, future dates and image uploads
 * that belong to the same cart.
 */
@Component
class CustomizationValidator {

    static final int TEXT_DEFAULT_MAX = 200;
    static final int LONG_TEXT_DEFAULT_MAX = 2000;

    private final CartFileService files;
    private final BusinessTime businessTime;

    CustomizationValidator(CartFileService files, BusinessTime businessTime) {
        this.files = files;
        this.businessTime = businessTime;
    }

    List<CartItemCustomization> validate(Cart cart, CartItem item, List<CustomizationFieldSnapshot> fields,
            Map<String, String> raw) {
        Map<String, String> values = new HashMap<>();
        if (raw != null) {
            raw.forEach((k, v) -> {
                if (v != null && !v.isBlank()) {
                    values.put(k, v.trim());
                }
            });
        }
        Map<String, CustomizationFieldSnapshot> byKey = new HashMap<>();
        fields.forEach(f -> byKey.put(f.key(), f));
        for (String key : values.keySet()) {
            if (!byKey.containsKey(key)) {
                throw new BusinessRuleException("UNKNOWN_CUSTOMIZATION_FIELD",
                        "This product has no personalization field \"" + key + "\".");
            }
        }
        List<CartItemCustomization> result = new ArrayList<>();
        for (CustomizationFieldSnapshot field : fields) {
            String value = values.get(field.key());
            if (value == null) {
                if (field.required()) {
                    throw new BusinessRuleException("CUSTOMIZATION_REQUIRED", field.label() + " is required.");
                }
                continue;
            }
            String type = field.type().name();
            switch (field.type()) {
                case TEXT, LONG_TEXT -> {
                    int max = field.maxLength() != null ? field.maxLength()
                            : field.type().name().equals("TEXT") ? TEXT_DEFAULT_MAX : LONG_TEXT_DEFAULT_MAX;
                    if (value.length() > Math.min(max, LONG_TEXT_DEFAULT_MAX)) {
                        throw invalid(field, "must be at most " + max + " characters");
                    }
                    result.add(new CartItemCustomization(item, field.key(), field.label(), type, value, null));
                }
                case SELECT -> {
                    if (field.options() == null || !field.options().contains(value)) {
                        throw invalid(field, "must be one of the listed options");
                    }
                    result.add(new CartItemCustomization(item, field.key(), field.label(), type, value, null));
                }
                case NUMBER -> {
                    try {
                        BigDecimal number = new BigDecimal(value);
                        if (number.signum() < 0 || number.compareTo(new BigDecimal("1000000")) > 0) {
                            throw invalid(field, "must be between 0 and 1,000,000");
                        }
                        result.add(new CartItemCustomization(item, field.key(), field.label(), type,
                                number.toPlainString(), null));
                    } catch (NumberFormatException ex) {
                        throw invalid(field, "must be a number");
                    }
                }
                case DATE -> {
                    try {
                        LocalDate date = LocalDate.parse(value);
                        if (date.isBefore(businessTime.today())) {
                            throw invalid(field, "cannot be in the past");
                        }
                        result.add(new CartItemCustomization(item, field.key(), field.label(), type, date.toString(),
                                null));
                    } catch (DateTimeParseException ex) {
                        throw invalid(field, "must be a date (YYYY-MM-DD)");
                    }
                }
                case IMAGE_UPLOAD -> {
                    UUID id;
                    try {
                        id = UUID.fromString(value);
                    } catch (IllegalArgumentException ex) {
                        throw invalid(field, "must be an uploaded image");
                    }
                    Long fileId = files.requireOwnedFile(cart, id);
                    result.add(new CartItemCustomization(item, field.key(), field.label(), type, null, fileId));
                }
                default -> throw invalid(field, "is not supported");
            }
        }
        return result;
    }

    private static BusinessRuleException invalid(CustomizationFieldSnapshot field, String reason) {
        return new BusinessRuleException("INVALID_CUSTOMIZATION", field.label() + " " + reason + ".");
    }
}
