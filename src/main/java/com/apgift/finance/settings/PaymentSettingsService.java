package com.apgift.finance.settings;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.stripe.StripeSandbox;
import com.apgift.finance.web.PaymentDtos.BankDetails;
import com.apgift.finance.web.PaymentDtos.MethodSetting;
import com.apgift.finance.web.PaymentDtos.PaymentMethodResponse;
import com.apgift.finance.web.PaymentDtos.PaymentSettingsPatch;
import com.apgift.finance.web.PaymentDtos.PaymentSettingsResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owner payment settings (Figma A14 Payment Settings tab) and the public list of checkout payment methods (C08).
 * Changes apply to new checkouts only; existing obligations keep their method.
 */
@Service
public class PaymentSettingsService {

    private static final String STALE = "This record was changed by someone else. Reload and try again.";
    static final String BANK_NOTE = "Bank details and reference are shown after the order is created.";

    private final PaymentSettingsRepository settings;
    private final AuditLogService audit;
    private final StripeSandbox stripe;

    public PaymentSettingsService(PaymentSettingsRepository settings, AuditLogService audit, StripeSandbox stripe) {
        this.settings = settings;
        this.audit = audit;
        this.stripe = stripe;
    }

    /** Enabled methods for checkout, in display order. Never includes bank account details. */
    @Transactional(readOnly = true)
    public List<PaymentMethodResponse> availableMethods() {
        PaymentSettings s = settings.current();
        List<PaymentMethodResponse> methods = new ArrayList<>();
        for (PaymentMethod m : PaymentMethod.values()) {
            if (isEnabled(s, m)) {
                methods.add(new PaymentMethodResponse(m, m.displayName(), m.description(),
                        m == PaymentMethod.BANK_TRANSFER ? BANK_NOTE : null));
            }
        }
        return methods;
    }

    /** Whether the method can be chosen now (Bank Transfer also needs complete bank details). */
    @Transactional(readOnly = true)
    public boolean isEnabled(PaymentMethod method) {
        return isEnabled(settings.current(), method);
    }

    /** Current bank details for showing transfer instructions of a confirmed order; null when not configured. */
    @Transactional(readOnly = true)
    public BankDetails bankDetails() {
        PaymentSettings s = settings.current();
        return s.hasCompleteBankDetails() ? toBankDetails(s) : null;
    }

    @Transactional(readOnly = true)
    public PaymentSettingsResponse get() {
        return toResponse(settings.current());
    }

    @Transactional
    public PaymentSettingsResponse update(PaymentSettingsPatch patch) {
        PaymentSettings s = settings.current();
        if (patch.version() != s.getVersion()) {
            throw new ConflictException("STALE_DATA", STALE);
        }
        Map<String, Object> before = snapshot(s);
        boolean cod = patch.codEnabled() == null ? s.isCodEnabled() : patch.codEnabled();
        boolean bank = patch.bankTransferEnabled() == null ? s.isBankTransferEnabled() : patch.bankTransferEnabled();
        String bankName = pick(patch.bankName(), s.getBankName());
        String branch = pick(patch.branch(), s.getBankBranch());
        String holder = pick(patch.accountHolder(), s.getAccountHolder());
        String number = pick(patch.accountNumber(), s.getAccountNumber());
        String instructions = pick(patch.instructions(), s.getTransferInstructions());
        if (!cod && !bank) {
            throw new BusinessRuleException("PAYMENT_METHOD_REQUIRED",
                    "Keep at least one payment method enabled so customers can check out.");
        }
        if (bank && (bankName == null || branch == null || holder == null || number == null)) {
            throw new BusinessRuleException("BANK_DETAILS_REQUIRED",
                    "Enter the bank name, branch, account holder and account number before enabling Bank Transfer.");
        }
        s.update(cod, bank, bankName, branch, holder, number, instructions);
        settings.saveAndFlush(s);
        audit.record("PAYMENT_SETTINGS_UPDATED", "PAYMENT_SETTINGS", PaymentSettings.ID,
                Map.of("before", before, "after", snapshot(s)));
        return toResponse(s);
    }

    private boolean isEnabled(PaymentSettings s, PaymentMethod m) {
        return switch (m) {
            case COD -> s.isCodEnabled();
            case BANK_TRANSFER -> s.isBankTransferEnabled() && s.hasCompleteBankDetails();
            case STRIPE -> stripe.enabled();
        };
    }

    private static String pick(String patched, String current) {
        if (patched == null) {
            return current;
        }
        String trimmed = patched.trim().replaceAll("\\s+", " ");
        return trimmed.isEmpty() ? null : trimmed;
    }

    private PaymentSettingsResponse toResponse(PaymentSettings s) {
        List<MethodSetting> methods = new ArrayList<>(List.of(
                new MethodSetting(PaymentMethod.COD, PaymentMethod.COD.displayName(),
                        "Customers pay when their order is delivered.", s.isCodEnabled()),
                new MethodSetting(PaymentMethod.BANK_TRANSFER, PaymentMethod.BANK_TRANSFER.displayName(),
                        "AP Gift reviews transfer proofs manually.", s.isBankTransferEnabled())));
        if (stripe.enabled()) {
            methods.add(new MethodSetting(PaymentMethod.STRIPE, PaymentMethod.STRIPE.displayName(),
                    "Test cards are processed in the Stripe sandbox.", true));
        }
        List<String> warnings = new ArrayList<>();
        if (!s.hasCompleteBankDetails()) {
            warnings.add("Bank Transfer is unavailable until the approved bank account details are entered.");
        }
        if (!s.isCodEnabled()) {
            warnings.add("Cash on Delivery is disabled.");
        }
        return new PaymentSettingsResponse(methods, toBankDetails(s), true, s.getVersion(), s.getUpdatedAt(),
                s.getUpdatedBy(), warnings);
    }

    private static BankDetails toBankDetails(PaymentSettings s) {
        return new BankDetails(s.getBankName(), s.getBankBranch(), s.getAccountHolder(), s.getAccountNumber(),
                s.getTransferInstructions());
    }

    /** Audit snapshot; the account number is masked so the audit log never holds it in full. */
    private static Map<String, Object> snapshot(PaymentSettings s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("codEnabled", s.isCodEnabled());
        m.put("bankTransferEnabled", s.isBankTransferEnabled());
        m.put("bankName", s.getBankName());
        m.put("branch", s.getBankBranch());
        m.put("accountHolder", s.getAccountHolder());
        m.put("accountNumber", mask(s.getAccountNumber()));
        m.put("instructionsChanged", s.getTransferInstructions() != null);
        return m;
    }

    static String mask(String accountNumber) {
        if (accountNumber == null) {
            return null;
        }
        String digits = accountNumber.replaceAll("[^0-9]", "");
        return digits.length() <= 4 ? "****" : "****" + digits.substring(digits.length() - 4);
    }
}
