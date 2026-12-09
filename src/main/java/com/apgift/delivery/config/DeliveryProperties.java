package com.apgift.delivery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Module 8 settings ({@code app.delivery}).
 *
 * @param devFixtures when true and no delivery areas exist, adds clearly labelled development fixtures (example
 *                    areas, charges and one example closure, all flagged dev_fixture). Never enable in production;
 *                    the values are examples, not approved business values.
 */
@ConfigurationProperties(prefix = "app.delivery")
public record DeliveryProperties(Boolean devFixtures) {

    public DeliveryProperties {
        devFixtures = devFixtures != null && devFixtures;
    }
}
