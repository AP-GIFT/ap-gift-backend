package com.apgift.accounts.address;

import java.util.List;

/** Address form limits and supported Sri Lankan district names. */
public record AddressOptionsResponse(int maxAddresses, List<String> districts) {
}
