package com.apgift.common.util;

import com.apgift.config.AppProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.springframework.stereotype.Component;

/**
 * Business dates (delivery dates, report ranges) use Asia/Colombo.
 * Timestamps are stored as UTC instants (timestamptz).
 */
@Component
public class BusinessTime {

    private final Clock clock;
    private final ZoneId zone;

    public BusinessTime(Clock clock, AppProperties properties) {
        this.clock = clock;
        this.zone = properties.businessTimeZone();
    }

    public ZoneId zone() {
        return zone;
    }

    public Instant now() {
        return Instant.now(clock);
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    public ZonedDateTime nowInBusinessZone() {
        return ZonedDateTime.now(clock.withZone(zone));
    }
}
