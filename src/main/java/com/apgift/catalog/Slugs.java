package com.apgift.catalog;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;

/** URL-friendly names for products and categories, for example "3-5-feet-teddy-bear". */
public final class Slugs {

    private Slugs() {
    }

    public static String of(String text, int maxLength) {
        String plain = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        String slug = plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        if (slug.length() > maxLength) {
            slug = slug.substring(0, maxLength).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "item" : slug;
    }

    /** A slug not yet taken, adding "-2", "-3" and so on when needed. */
    public static String unique(String text, int maxLength, Predicate<String> taken) {
        String base = of(text, maxLength - 4);
        String candidate = base;
        for (int i = 2; taken.test(candidate); i++) {
            candidate = base + "-" + i;
        }
        return candidate;
    }
}
