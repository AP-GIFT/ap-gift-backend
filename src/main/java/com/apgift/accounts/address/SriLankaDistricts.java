package com.apgift.accounts.address;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The 25 administrative districts of Sri Lanka, matching the frontend address form.
 * Canonicalizes casing and whitespace for known districts while preserving custom
 * test or special-zone names unchanged.
 */
public final class SriLankaDistricts {

    public static final List<String> ALL = List.of(
            "Ampara", "Anuradhapura", "Badulla", "Batticaloa", "Colombo",
            "Galle", "Gampaha", "Hambantota", "Jaffna", "Kalutara",
            "Kandy", "Kegalle", "Kilinochchi", "Kurunegala", "Mannar",
            "Matale", "Matara", "Monaragala", "Mullaitivu", "Nuwara Eliya",
            "Polonnaruwa", "Puttalam", "Ratnapura", "Trincomalee", "Vavuniya");

    private static final Map<String, String> BY_LOWER = ALL.stream()
            .collect(Collectors.toUnmodifiableMap(d -> d.toLowerCase(Locale.ROOT), Function.identity()));

    private SriLankaDistricts() {
    }

    /** Collapses extra whitespace and returns the canonical Sri Lankan district name when recognized. */
    public static String canonicalize(String raw) {
        if (raw == null) {
            return null;
        }
        String collapsed = raw.trim().replaceAll("\\s+", " ");
        if (collapsed.isEmpty()) {
            return collapsed;
        }
        return BY_LOWER.getOrDefault(collapsed.toLowerCase(Locale.ROOT), collapsed);
    }

    public static boolean isKnown(String raw) {
        if (raw == null) {
            return false;
        }
        String collapsed = raw.trim().replaceAll("\\s+", " ");
        return BY_LOWER.containsKey(collapsed.toLowerCase(Locale.ROOT));
    }
}
