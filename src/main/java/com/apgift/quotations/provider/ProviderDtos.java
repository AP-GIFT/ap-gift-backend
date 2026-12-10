package com.apgift.quotations.provider;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class ProviderDtos {

    private ProviderDtos() {
    }

    public record ProviderRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull ServiceType serviceType,
            @Size(max = 120) String contactPerson,
            @Size(max = 30) String phone,
            @Email @Size(max = 254) String email,
            @Size(max = 300) String address,
            @Min(0) @Max(60) Integer defaultLeadDays,
            @Size(max = 1000) String notes,
            Boolean active,
            Long version) {
    }

    public record ProviderView(long id, String name, String serviceType, String contactPerson, String phone,
            String email, String address, int defaultLeadDays, String notes, boolean active, long openJobs,
            Instant updatedAt, long version) {
    }
}
