package com.apgift.finance.web;

import com.apgift.common.web.ApiPaths;
import com.apgift.finance.settings.PaymentSettingsService;
import com.apgift.finance.web.PaymentDtos.PaymentMethodResponse;
import com.apgift.finance.web.PaymentDtos.PaymentSettingsPatch;
import com.apgift.finance.web.PaymentDtos.PaymentSettingsResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public checkout payment methods (C08) and owner payment settings (A14). Owner role is enforced for /admin/** by
 * SecurityConfig.
 */
@RestController
public class PaymentSettingsController {

    private final PaymentSettingsService service;

    public PaymentSettingsController(PaymentSettingsService service) {
        this.service = service;
    }

    @GetMapping(ApiPaths.V1 + "/payment-methods")
    public List<PaymentMethodResponse> methods() {
        return service.availableMethods();
    }

    @GetMapping(ApiPaths.ADMIN + "/settings/payments")
    public PaymentSettingsResponse get() {
        return service.get();
    }

    @PatchMapping(ApiPaths.ADMIN + "/settings/payments")
    public PaymentSettingsResponse update(@Valid @RequestBody PaymentSettingsPatch patch) {
        return service.update(patch);
    }
}
