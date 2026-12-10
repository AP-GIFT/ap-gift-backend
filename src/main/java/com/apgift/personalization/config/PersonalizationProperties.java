package com.apgift.personalization.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Module 3 settings ({@code app.personalization}). Option lists are configurable preferences shown in the gift box
 * builder; they are requests to the owner, not priced services.
 *
 * @param guestCartTtl     idle time after which a guest cart cookie is no longer honoured
 * @param cookieSecure     Secure flag of the guest cart cookie (true outside plain-HTTP development)
 * @param maxLineQuantity  maximum quantity of one cart line or gift box item
 * @param maxCartItems     maximum number of top-level cart items
 * @param maxGiftBoxUnits  maximum number of product units inside one gift box
 * @param bulkMinQuantity  smallest quantity accepted for a bulk purchase inquiry
 * @param minLeadWorkingDays minimum working days before a preferred bulk delivery date (Sundays excluded)
 * @param cookieSameSite   SameSite of the guest cart cookie: Lax (default, frontend and API on the same site) or None
 *                         (cross-site hosting; then the cookie must also be Secure)
 */
@ConfigurationProperties(prefix = "app.personalization")
public record PersonalizationProperties(Duration guestCartTtl, Boolean cookieSecure, Integer maxLineQuantity,
        Integer maxCartItems, Integer maxGiftBoxUnits, Integer maxGiftBoxSpecialItems, Integer maxCartFiles,
        Integer guestCartsPerHour, Integer uploadsPerHour, Integer bulkMinQuantity, Integer minLeadWorkingDays,
        List<String> occasions, List<String> relationships, List<String> boxStyles, List<String> boxColours,
        List<String> wrappingStyles, String cookieSameSite) {

    public PersonalizationProperties {
        guestCartTtl = guestCartTtl == null ? Duration.ofDays(30) : guestCartTtl;
        cookieSecure = cookieSecure == null || cookieSecure;
        cookieSameSite = cookieSameSite == null || cookieSameSite.isBlank() ? "Lax" : cookieSameSite.trim();
        if (!List.of("Lax", "Strict", "None").contains(cookieSameSite)) {
            throw new IllegalStateException("CART_COOKIE_SAMESITE must be Lax, Strict or None");
        }
        if (cookieSameSite.equals("None") && !cookieSecure) {
            throw new IllegalStateException("CART_COOKIE_SAMESITE=None needs CART_COOKIE_SECURE=true");
        }
        maxLineQuantity = maxLineQuantity == null ? 20 : maxLineQuantity;
        maxCartItems = maxCartItems == null ? 30 : maxCartItems;
        maxGiftBoxUnits = maxGiftBoxUnits == null ? 12 : maxGiftBoxUnits;
        maxGiftBoxSpecialItems = maxGiftBoxSpecialItems == null ? 3 : maxGiftBoxSpecialItems;
        maxCartFiles = maxCartFiles == null ? 30 : maxCartFiles;
        guestCartsPerHour = guestCartsPerHour == null ? 30 : guestCartsPerHour;
        uploadsPerHour = uploadsPerHour == null ? 30 : uploadsPerHour;
        bulkMinQuantity = bulkMinQuantity == null ? 10 : bulkMinQuantity;
        minLeadWorkingDays = minLeadWorkingDays == null ? 3 : minLeadWorkingDays;
        occasions = orDefault(occasions, List.of("Birthday", "Valentine's Day", "Anniversary", "Graduation",
                "Thank You", "Other"));
        relationships = orDefault(relationships, List.of("Partner", "Friend", "Parent", "Child", "Family Member",
                "Other"));
        boxStyles = orDefault(boxStyles, List.of("Classic Gift Box", "Ribbon Gift Box", "Premium Gift Box",
                "Let the Owner Choose"));
        boxColours = orDefault(boxColours, List.of("Rose pink", "Cream", "Gold", "White", "Pastel blue",
                "Let the owner choose"));
        wrappingStyles = orDefault(wrappingStyles, List.of("Cream tissue and rose ribbon", "Gold ribbon",
                "Simple kraft wrap", "Let the owner choose"));
    }

    private static List<String> orDefault(List<String> values, List<String> fallback) {
        return values == null || values.isEmpty() ? fallback : List.copyOf(values);
    }
}
