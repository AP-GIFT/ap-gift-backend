package com.apgift.delivery.report;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * RFC 4180 CSV with spreadsheet formula-injection protection: every text cell that starts with =, +, -, @, a tab or
 * a carriage return (after leading spaces) is prefixed with an apostrophe so spreadsheet programs show it as text.
 * Numbers are written by the server from BigDecimal values only. Output starts with a UTF-8 BOM for Excel.
 */
public final class CsvWriter {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final StringBuilder out = new StringBuilder("﻿");
    private final ZoneId zone;

    public CsvWriter(ZoneId zone) {
        this.zone = zone;
    }

    public CsvWriter row(List<?> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(cell(cells.get(i)));
        }
        out.append("\r\n");
        return this;
    }

    public CsvWriter row(Object... cells) {
        return row(java.util.Arrays.asList(cells));
    }

    public byte[] bytes() {
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    String cell(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof BigDecimal b) {
            return b.toPlainString();
        }
        if (value instanceof Integer || value instanceof Long) {
            return value.toString();
        }
        if (value instanceof Boolean b) {
            return b ? "Yes" : "No";
        }
        if (value instanceof LocalDate d) {
            return d.toString();
        }
        if (value instanceof Instant t) {
            return DATE_TIME.format(t.atZone(zone));
        }
        return quote(safeText(value.toString()));
    }

    /** Neutralises spreadsheet formulas in text cells. */
    public static String safeText(String text) {
        String trimmed = text.stripLeading();
        if (!trimmed.isEmpty() && "=+-@\t\r".indexOf(trimmed.charAt(0)) >= 0
                || !text.isEmpty() && "\t\r".indexOf(text.charAt(0)) >= 0) {
            return "'" + text;
        }
        return text;
    }

    private static String quote(String text) {
        return '"' + text.replace("\"", "\"\"") + '"';
    }
}
