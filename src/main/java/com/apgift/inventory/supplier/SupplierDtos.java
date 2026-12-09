package com.apgift.inventory.supplier;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public final class SupplierDtos {

    private SupplierDtos() {
    }

    public record SupplierRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 120) String contactPerson,
            @Size(max = 30) @Pattern(regexp = "^$|^[+0-9 ()-]{7,30}$", message = "must be a valid phone number")
            String phone,
            @Size(max = 254) @Email String email,
            @Size(max = 300) String address,
            @Size(max = 60) String supplierType,
            @Size(max = 1000) String notes,
            Boolean active,
            Long version) {
    }

    /**
     * @param totalPurchases     value of the supplier's purchases that are not cancelled (Module 6)
     * @param outstandingBalance from Module 7; null while finance is not connected
     */
    public record SupplierRow(Long id, String name, String contactPerson, String phone, String email,
            String supplierType, boolean active, long purchaseCount, BigDecimal totalPurchases,
            LocalDate lastPurchaseDate, BigDecimal outstandingBalance) {
    }

    public record SupplierDetail(Long id, String name, String contactPerson, String phone, String email,
            String address, String supplierType, String notes, boolean active, long purchaseCount,
            BigDecimal totalPurchases, LocalDate lastPurchaseDate, BigDecimal outstandingBalance,
            boolean financeConnected, Instant createdAt, Instant updatedAt, long version) {
    }
}
