package com.apgift.catalog.integration;

import java.util.Collection;
import java.util.Map;

/**
 * Contract for Module 6 (inventory), the exclusive owner of stock quantities. Module 6 provides one
 * Spring bean implementing this interface; the catalog never stores or calculates stock itself.
 *
 * <p>Until that bean exists the catalog reports availability as UNKNOWN ("not connected") instead of
 * inventing stock. Implementations must be read-only, fast (one query for all ids) and must return an
 * entry only for variants they track; missing ids are treated as UNKNOWN.
 */
public interface StockAvailabilityProvider {

    /** Availability for the given catalog variant ids. */
    Map<Long, StockAvailability> availabilityOf(Collection<Long> variantIds);
}
