package com.apgift.config;

import java.time.ZoneId;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Application settings under the "app" prefix in application.yml.
 *
 * @param cors             allowed browser origins (the frontend URLs)
 * @param businessTimeZone time zone for business dates such as delivery dates
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(Cors cors, ZoneId businessTimeZone) {

    public AppProperties {
        if (cors == null) {
            cors = new Cors(List.of("http://localhost:5173"));
        }
        if (businessTimeZone == null) {
            businessTimeZone = ZoneId.of("Asia/Colombo");
        }
    }

    public record Cors(List<String> allowedOrigins) {
    }
}
