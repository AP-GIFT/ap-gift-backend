package com.apgift.finance.settings;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The single payment settings row (id 1), Figma A14 Payment Settings. Only Cash on Delivery and Bank Transfer exist;
 * there is no card gateway. Bank Transfer can only be on when all approved account details are present (also a
 * database check).
 */
@Entity
@Table(name = "payment_settings")
public class PaymentSettings extends AuditableEntity {

    public static final short ID = 1;

    @Id
    private Short id;

    @Column(name = "cod_enabled", nullable = false)
    private boolean codEnabled;

    @Column(name = "bank_transfer_enabled", nullable = false)
    private boolean bankTransferEnabled;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "bank_branch", length = 100)
    private String bankBranch;

    @Column(name = "account_holder", length = 120)
    private String accountHolder;

    @Column(name = "account_number", length = 40)
    private String accountNumber;

    @Column(name = "transfer_instructions", length = 1000)
    private String transferInstructions;

    protected PaymentSettings() {
    }

    public void update(boolean codEnabled, boolean bankTransferEnabled, String bankName, String bankBranch,
            String accountHolder, String accountNumber, String transferInstructions) {
        this.codEnabled = codEnabled;
        this.bankTransferEnabled = bankTransferEnabled;
        this.bankName = bankName;
        this.bankBranch = bankBranch;
        this.accountHolder = accountHolder;
        this.accountNumber = accountNumber;
        this.transferInstructions = transferInstructions;
    }

    public boolean hasCompleteBankDetails() {
        return bankName != null && bankBranch != null && accountHolder != null && accountNumber != null;
    }

    public boolean isCodEnabled() {
        return codEnabled;
    }

    public boolean isBankTransferEnabled() {
        return bankTransferEnabled;
    }

    public String getBankName() {
        return bankName;
    }

    public String getBankBranch() {
        return bankBranch;
    }

    public String getAccountHolder() {
        return accountHolder;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public String getTransferInstructions() {
        return transferInstructions;
    }
}
