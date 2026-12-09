package com.apgift.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.finance.api.OrderType;
import com.apgift.finance.api.PaymentContracts.ObligationRequest;
import com.apgift.finance.api.PaymentContracts.PaymentSummary;
import com.apgift.finance.api.PaymentContracts.ProofSubmission;
import com.apgift.finance.api.PaymentContracts.ProofView;
import com.apgift.finance.api.PaymentContracts.RecordPaymentCommand;
import com.apgift.finance.api.PaymentContracts.TransactionView;
import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.api.PaymentMethodValidator;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.finance.api.PaymentProofService;
import com.apgift.finance.api.PaymentRecordingService;
import com.apgift.finance.api.PaymentStatus;
import com.apgift.finance.payment.PaymentTransactionRepository;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Module 7 Part A end-to-end tests on an isolated local PostgreSQL database (each test is rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class PaymentIntegrationTest {

    private static final String SETTINGS = "/api/v1/admin/settings/payments";
    private static final String PASSWORD = "Teddy2026pass";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H',
            'D', 'R', 0, 0, 0, 1};

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DB_URL");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.flyway.url", () -> url);
        registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
        registry.add("app.security.jwt.secret", () -> UUID.randomUUID() + "-" + UUID.randomUUID());
        registry.add("app.security.owner.email", () -> "");
        registry.add("app.security.owner.password", () -> "");
        registry.add("app.security.rate-limit.login-per-ip", () -> "100000");
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private PaymentObligationService obligations;
    @Autowired
    private PaymentProofService proofs;
    @Autowired
    private PaymentRecordingService recording;
    @Autowired
    private PaymentMethodValidator validator;
    @Autowired
    private PaymentTransactionRepository ledger;

    private Session owner;
    private Session customer;
    private Session otherCustomer;

    private record Session(long id, String token) {
    }

    @BeforeEach
    void setUp() throws Exception {
        owner = signIn(UserRole.OWNER);
        customer = signIn(UserRole.CUSTOMER);
        otherCustomer = signIn(UserRole.CUSTOMER);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    // Settings and public methods

    @Test
    void defaultsOfferOnlyCashOnDeliveryAndNoBankDetails() throws Exception {
        mockMvc.perform(get("/api/v1/payment-methods")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].code").value("COD"))
                .andExpect(jsonPath("$[0].name").value("Cash on Delivery"));
        mockMvc.perform(bearer(get(SETTINGS), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.methods[0].enabled").value(true))
                .andExpect(jsonPath("$.methods[1].code").value("BANK_TRANSFER"))
                .andExpect(jsonPath("$.methods[1].enabled").value(false))
                .andExpect(jsonPath("$.manualVerificationRequired").value(true))
                .andExpect(jsonPath("$.warnings[0]").exists());
    }

    @Test
    void ownerConfiguresBankTransferAndPublicListNeverShowsAccountDetails() throws Exception {
        long version = version();
        mockMvc.perform(bearer(patch(SETTINGS), owner).content(
                        "{\"bankTransferEnabled\":true,\"version\":" + version + "}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BANK_DETAILS_REQUIRED"));
        enableBankTransfer();
        String body = mockMvc.perform(get("/api/v1/payment-methods")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[1].code").value("BANK_TRANSFER"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("1234").doesNotContain("Test Holder");
        mockMvc.perform(bearer(get(SETTINGS), owner)).andExpect(jsonPath("$.bankDetails.accountNumber")
                .value("1234 5678 9012")).andExpect(jsonPath("$.methods[1].enabled").value(true));
    }

    @Test
    void settingsValidationAndStaleVersion() throws Exception {
        long version = version();
        mockMvc.perform(bearer(patch(SETTINGS), owner).content("{\"codEnabled\":false,\"version\":" + version + "}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PAYMENT_METHOD_REQUIRED"));
        mockMvc.perform(bearer(patch(SETTINGS), owner).content("{\"accountNumber\":\"12ab\",\"version\":" + version
                + "}")).andExpect(status().isBadRequest());
        mockMvc.perform(bearer(patch(SETTINGS), owner).content("{\"bankName\":\"Test Bank\",\"version\":" + version
                + "}")).andExpect(status().isOk()).andExpect(jsonPath("$.bankDetails.bankName").value("Test Bank"));
        mockMvc.perform(bearer(patch(SETTINGS), owner).content("{\"bankName\":\"Other\",\"version\":" + version
                + "}")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_DATA"));
    }

    @Test
    void onlyTheOwnerCanReadOrChangePaymentSettings() throws Exception {
        mockMvc.perform(bearer(get(SETTINGS), customer)).andExpect(status().isForbidden());
        mockMvc.perform(bearer(patch(SETTINGS), customer).content("{\"codEnabled\":true,\"version\":0}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(SETTINGS)).andExpect(status().isUnauthorized());
    }

    // Method validation and obligations

    @Test
    void checkoutMethodValidationFollowsSettings() throws Exception {
        assertThat(validator.requireAvailable("COD")).isEqualTo(PaymentMethod.COD);
        assertThatThrownBy(() -> validator.requireAvailable("BANK_TRANSFER")).extracting("code")
                .isEqualTo("PAYMENT_METHOD_UNAVAILABLE");
        assertThatThrownBy(() -> validator.requireAvailable("CARD")).extracting("code")
                .isEqualTo("PAYMENT_METHOD_NOT_SUPPORTED");
        enableBankTransfer();
        assertThat(validator.requireAvailable("bank_transfer")).isEqualTo(PaymentMethod.BANK_TRANSFER);
    }

    @Test
    void obligationIsIdempotentAndUniquePerOrder() {
        ObligationRequest request = new ObligationRequest(9001, "APG-TEST-9001", customer.id(), OrderType.STANDARD,
                PaymentMethod.COD, new BigDecimal("6900.00"), false, "order:9001:confirm");
        PaymentSummary first = obligations.createForConfirmedOrder(request);
        assertThat(first.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(first.amountDue()).isEqualTo(new BigDecimal("6900.00"));
        assertThat(first.outstanding()).isEqualTo(new BigDecimal("6900.00"));
        assertThat(obligations.createForConfirmedOrder(request)).isEqualTo(first);
        assertThatThrownBy(() -> obligations.createForConfirmedOrder(new ObligationRequest(9001, "APG-TEST-9001",
                customer.id(), OrderType.STANDARD, PaymentMethod.COD, new BigDecimal("6900.00"), false, "other-key")))
                .extracting("code").isEqualTo("PAYMENT_OBLIGATION_EXISTS");
        assertThatThrownBy(() -> obligations.createForConfirmedOrder(new ObligationRequest(9001, "APG-TEST-9001",
                customer.id(), OrderType.STANDARD, PaymentMethod.COD, new BigDecimal("7000.00"), false,
                "order:9001:confirm"))).extracting("code").isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void customOrdersOweNothingBeforeQuotationAcceptance() {
        assertThat(obligations.summaryForOrder(9002, "APG-TEST-9002").status()).isEqualTo(PaymentStatus.NOT_DUE);
        assertThatThrownBy(() -> obligations.createForConfirmedOrder(new ObligationRequest(9002, "APG-TEST-9002",
                customer.id(), OrderType.CUSTOM, PaymentMethod.COD, new BigDecimal("3250.00"), false, "q-9002")))
                .extracting("code").isEqualTo("QUOTATION_NOT_ACCEPTED");
        PaymentSummary accepted = obligations.createForConfirmedOrder(new ObligationRequest(9002, "APG-TEST-9002",
                customer.id(), OrderType.CUSTOM, PaymentMethod.COD, new BigDecimal("3250.00"), true, "q-9002"));
        assertThat(accepted.status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void obligationRejectsBadMoneyAndUnavailableMethods() {
        assertThatThrownBy(() -> obligations.createForConfirmedOrder(new ObligationRequest(9003, "APG-TEST-9003",
                customer.id(), OrderType.STANDARD, PaymentMethod.COD, new BigDecimal("10.005"), false, "k-9003")))
                .extracting("code").isEqualTo("AMOUNT_PRECISION");
        assertThatThrownBy(() -> obligations.createForConfirmedOrder(new ObligationRequest(9003, "APG-TEST-9003",
                customer.id(), OrderType.STANDARD, PaymentMethod.COD, BigDecimal.ZERO, false, "k-9003")))
                .extracting("code").isEqualTo("AMOUNT_INVALID");
        assertThatThrownBy(() -> obligations.createForConfirmedOrder(new ObligationRequest(9003, "APG-TEST-9003",
                customer.id(), OrderType.STANDARD, PaymentMethod.BANK_TRANSFER, new BigDecimal("100.00"), false,
                "k-9003"))).extracting("code").isEqualTo("PAYMENT_METHOD_UNAVAILABLE");
    }

    // Receipts, verification and balances

    @Test
    void receiptUploadDoesNotMarkPaidAndOnlyOwnerVerifies() throws Exception {
        enableBankTransfer();
        obligations.createForConfirmedOrder(new ObligationRequest(9010, "APG-TEST-9010", customer.id(),
                OrderType.STANDARD, PaymentMethod.BANK_TRANSFER, new BigDecimal("6900.00"), false, "k-9010"));
        assertThat(obligations.bankTransferInstructions(9010, customer.id()).accountNumber())
                .isEqualTo("1234 5678 9012");
        assertThatThrownBy(() -> obligations.bankTransferInstructions(9010, otherCustomer.id())).extracting("code")
                .isEqualTo("PAYMENT_NOT_FOUND");

        ProofView proof = proofs.submit(9010, customer.id(), receipt(), new ProofSubmission(
                new BigDecimal("2500.50"), "TRF-0042", LocalDate.now().minusDays(1), "proof-1"));
        assertThat(proof.status()).isEqualTo("SUBMITTED");
        PaymentSummary afterUpload = obligations.summaryForOrder(9010, "APG-TEST-9010");
        assertThat(afterUpload.status()).isEqualTo(PaymentStatus.AWAITING_VERIFICATION);
        assertThat(afterUpload.amountPaid()).isEqualTo(new BigDecimal("0.00"));
        assertThat(afterUpload.outstanding()).isEqualTo(new BigDecimal("6900.00"));

        // retry with the same key returns the same proof; same bank reference with a new key is a duplicate
        assertThat(proofs.submit(9010, customer.id(), receipt(), new ProofSubmission(new BigDecimal("2500.50"),
                "TRF-0042", LocalDate.now(), "proof-1")).id()).isEqualTo(proof.id());
        assertThatThrownBy(() -> proofs.submit(9010, customer.id(), receipt(), new ProofSubmission(
                new BigDecimal("2500.50"), "trf-0042", LocalDate.now(), "proof-2")))
                .extracting("code").isEqualTo("DUPLICATE_PAYMENT_PROOF");
        assertThatThrownBy(() -> proofs.submit(9010, otherCustomer.id(), receipt(), new ProofSubmission(
                new BigDecimal("1.00"), "X", LocalDate.now(), "proof-3"))).extracting("code")
                .isEqualTo("PAYMENT_NOT_FOUND");

        // the receipt file is private: uploader and owner only
        mockMvc.perform(bearer(get(proof.fileUrl()), customer)).andExpect(status().isOk());
        mockMvc.perform(bearer(get(proof.fileUrl()), owner)).andExpect(status().isOk());
        mockMvc.perform(bearer(get(proof.fileUrl()), otherCustomer)).andExpect(status().isNotFound());
        mockMvc.perform(get(proof.fileUrl())).andExpect(status().isNotFound());

        RecordPaymentCommand verify = new RecordPaymentCommand(9010, PaymentMethod.BANK_TRANSFER,
                new BigDecimal("2500.50"), LocalDate.now(), null, proof.id(), "verify-proof-1", null);
        actAs(customer, UserRole.CUSTOMER);
        assertThatThrownBy(() -> recording.recordPayment(verify)).extracting("code").isEqualTo("OWNER_ONLY");

        actAs(owner, UserRole.OWNER);
        TransactionView tx = recording.recordPayment(verify);
        assertThat(recording.recordPayment(verify).id()).isEqualTo(tx.id());
        assertThat(ledger.findAll()).filteredOn(t -> t.getIdempotencyKey().equals("verify-proof-1")).hasSize(1);
        assertThatThrownBy(() -> recording.recordPayment(new RecordPaymentCommand(9010, PaymentMethod.BANK_TRANSFER,
                new BigDecimal("2500.50"), LocalDate.now(), null, proof.id(), "verify-again", null)))
                .extracting("code").isEqualTo("PAYMENT_PROOF_ALREADY_REVIEWED");

        PaymentSummary partial = obligations.summaryForOrder(9010, "APG-TEST-9010");
        assertThat(partial.status()).isEqualTo(PaymentStatus.PARTIALLY_PAID);
        assertThat(partial.outstanding()).isEqualTo(new BigDecimal("4399.50"));

        assertThatThrownBy(() -> recording.recordPayment(new RecordPaymentCommand(9010, PaymentMethod.BANK_TRANSFER,
                new BigDecimal("4399.51"), LocalDate.now(), "TRF-2", null, "pay-2", null)))
                .extracting("code").isEqualTo("PAYMENT_EXCEEDS_OUTSTANDING");
        recording.recordPayment(new RecordPaymentCommand(9010, PaymentMethod.BANK_TRANSFER, new BigDecimal("4399.50"),
                LocalDate.now(), "TRF-2", null, "pay-2", null));
        PaymentSummary paid = obligations.summaryForOrder(9010, "APG-TEST-9010");
        assertThat(paid.status()).isEqualTo(PaymentStatus.PAID);
        assertThat(paid.amountPaid()).isEqualTo(new BigDecimal("6900.00"));
        assertThat(paid.outstanding()).isEqualTo(new BigDecimal("0.00"));
        assertThatThrownBy(() -> obligations.cancelForOrder(9010, "test")).extracting("code")
                .isEqualTo("PAYMENT_ALREADY_RECORDED");
    }

    @Test
    void rejectedReceiptReturnsToPendingAndCashIsRecordedByOwner() throws Exception {
        enableBankTransfer();
        obligations.createForConfirmedOrder(new ObligationRequest(9020, "APG-TEST-9020", customer.id(),
                OrderType.STANDARD, PaymentMethod.BANK_TRANSFER, new BigDecimal("1500.00"), false, "k-9020"));
        ProofView proof = proofs.submit(9020, customer.id(), receipt(), new ProofSubmission(new BigDecimal("1500"),
                "REF-1", LocalDate.now(), "p-9020"));
        actAs(owner, UserRole.OWNER);
        recording.rejectProof(9020, proof.id(), "The amount on the receipt is unreadable.");
        assertThat(obligations.summaryForOrder(9020, "APG-TEST-9020").status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(proofs.listForCustomer(9020, customer.id()).getFirst().reviewNote())
                .isEqualTo("The amount on the receipt is unreadable.");

        obligations.createForConfirmedOrder(new ObligationRequest(9021, "APG-TEST-9021", customer.id(),
                OrderType.STANDARD, PaymentMethod.COD, new BigDecimal("990.99"), false, "k-9021"));
        assertThatThrownBy(() -> proofs.submit(9021, customer.id(), receipt(), new ProofSubmission(
                new BigDecimal("990.99"), "R", LocalDate.now(), "p-9021"))).extracting("code")
                .isEqualTo("PAYMENT_METHOD_MISMATCH");
        recording.recordPayment(new RecordPaymentCommand(9021, PaymentMethod.COD, new BigDecimal("990.99"),
                LocalDate.now(), null, null, "cod-9021", "Collected by courier"));
        assertThat(obligations.summariesForOrders(List.of(9020L, 9021L, 9999L)))
                .hasSize(2).extractingByKey(9021L).extracting(PaymentSummary::status).isEqualTo(PaymentStatus.PAID);
    }

    // Helpers

    private void enableBankTransfer() throws Exception {
        mockMvc.perform(bearer(patch(SETTINGS), owner).content("""
                        {"bankTransferEnabled":true,"bankName":"Test Bank","branch":"Test Branch",
                        "accountHolder":"Test Holder","accountNumber":"1234 5678 9012","version":%d}
                        """.formatted(version())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.methods[1].enabled").value(true));
    }

    private long version() throws Exception {
        Number n = JsonPath.read(mockMvc.perform(bearer(get(SETTINGS), owner)).andReturn().getResponse()
                .getContentAsString(), "$.version");
        return n.longValue();
    }

    private static MockMultipartFile receipt() {
        return new MockMultipartFile("file", "receipt.png", "image/png", PNG);
    }

    private static void actAs(Session session, UserRole role) {
        Jwt jwt = Jwt.withTokenValue("test").header("alg", "none").subject(String.valueOf(session.id()))
                .claim("role", role.name()).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private Session signIn(UserRole role) throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = role.name().toLowerCase() + suffix + "@finance.apgift.local";
        String phone = "+9477" + "%07d".formatted(Long.parseLong(suffix));
        User user = users.saveAndFlush(new User("Test " + role, email, phone, encoder.encode(PASSWORD), role));
        String body = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Session(user.getId(), JsonPath.read(body, "$.accessToken"));
    }

    private static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder builder, Session session) {
        return builder.header("Authorization", "Bearer " + session.token()).contentType(MediaType.APPLICATION_JSON);
    }
}
