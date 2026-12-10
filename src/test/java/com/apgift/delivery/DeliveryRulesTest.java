package com.apgift.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import com.apgift.delivery.record.DeliveryStatus;
import com.apgift.delivery.report.CsvWriter;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pure rules of Module 8 Part B: delivery transitions and CSV formula-injection protection. */
class DeliveryRulesTest {

    @Test
    void handoffIsTheOnlyWayFromSchedulingToTheCourierStages() {
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.PENDING, DeliveryStatus.SCHEDULED, false)).isTrue();
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.SCHEDULED, DeliveryStatus.DELIVERED, false)).isFalse();
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.SCHEDULED, DeliveryStatus.IN_TRANSIT, false)).isFalse();
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.SCHEDULED, DeliveryStatus.HANDED_TO_COURIER, false)).isTrue();
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.HANDED_TO_COURIER, DeliveryStatus.DELIVERED, true)).isTrue();
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.HANDED_TO_COURIER, DeliveryStatus.CANCELLED, true)).isFalse();
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.DELAYED, DeliveryStatus.SCHEDULED, false)).isTrue();
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.DELAYED, DeliveryStatus.SCHEDULED, true)).isFalse();
        assertThat(DeliveryStatus.mayMove(DeliveryStatus.RETURNED, DeliveryStatus.HANDED_TO_COURIER, true)).isTrue();
        for (DeliveryStatus to : DeliveryStatus.values()) {
            assertThat(DeliveryStatus.mayMove(DeliveryStatus.DELIVERED, to, true)).isFalse();
            assertThat(DeliveryStatus.mayMove(DeliveryStatus.CANCELLED, to, false)).isFalse();
        }
    }

    @Test
    void csvNeutralisesFormulasButKeepsNumbers() {
        for (String bad : List.of("=1+1", "+cmd", "-2+3", "@SUM(A1)", "\tx", "\rx", "  =1+1")) {
            assertThat(CsvWriter.safeText(bad)).startsWith("'");
        }
        assertThat(CsvWriter.safeText("Teddy = love")).isEqualTo("Teddy = love");
        CsvWriter w = new CsvWriter(ZoneId.of("Asia/Colombo"));
        w.row("a\"b", new BigDecimal("-120.50"), 3, null, true);
        String s = new String(w.bytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(s).isEqualTo("﻿\"a\"\"b\",-120.50,3,,Yes\r\n");
        assertThat(Arrays.asList(DeliveryStatus.values())).hasSize(10);
    }
}
