package com.apgift.delivery.settings;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliverySettingsRepository extends JpaRepository<DeliverySettings, Short> {

    default DeliverySettings current() {
        return findById(DeliverySettings.ID)
                .orElseThrow(() -> new IllegalStateException("delivery_settings row 1 is missing (migration not applied)"));
    }
}
