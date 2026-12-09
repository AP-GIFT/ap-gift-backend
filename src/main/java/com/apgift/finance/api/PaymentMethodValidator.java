package com.apgift.finance.api;

import com.apgift.common.exception.BusinessRuleException;
import com.apgift.finance.settings.PaymentSettingsService;
import java.util.Locale;
import org.springframework.stereotype.Service;

/** Validates the customer's payment method choice for Module 4 checkout (and Module 5 custom order preference). */
@Service
public class PaymentMethodValidator {

    private final PaymentSettingsService settings;

    public PaymentMethodValidator(PaymentSettingsService settings) {
        this.settings = settings;
    }

    /** Parses a client-supplied code. Anything but COD or BANK_TRANSFER (for example CARD) is refused. */
    public PaymentMethod parse(String code) {
        if (code == null || code.isBlank()) {
            throw new BusinessRuleException("PAYMENT_METHOD_REQUIRED", "Choose a payment method.");
        }
        try {
            return PaymentMethod.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessRuleException("PAYMENT_METHOD_NOT_SUPPORTED",
                    "Only Cash on Delivery and Bank Transfer are accepted.");
        }
    }

    /** Ensures the method is currently offered. Returns it for chaining. */
    public PaymentMethod requireAvailable(PaymentMethod method) {
        if (method == null) {
            throw new BusinessRuleException("PAYMENT_METHOD_REQUIRED", "Choose a payment method.");
        }
        if (!settings.isEnabled(method)) {
            throw new BusinessRuleException("PAYMENT_METHOD_UNAVAILABLE",
                    method.displayName() + " is not available at the moment. Choose another payment method.");
        }
        return method;
    }

    public PaymentMethod requireAvailable(String code) {
        return requireAvailable(parse(code));
    }
}
