package com.apgift.finance.settings;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentSettingsRepository extends JpaRepository<PaymentSettings, Short> {

    default PaymentSettings current() {
        return findById(PaymentSettings.ID)
                .orElseThrow(() -> new IllegalStateException("payment_settings row 1 is missing (migration not applied)"));
    }
}
