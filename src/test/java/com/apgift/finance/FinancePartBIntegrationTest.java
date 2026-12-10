package com.apgift.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.ZoneId;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Module 7 Part B end-to-end tests through the real order, inventory and job modules on an isolated local PostgreSQL
 * database (each test is rolled back). Never runs against a remote database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class FinancePartBIntegrationTest {

    private static final String PASSWORD = "Teddy2026pass";
    private static final String ADMIN = "/api/v1/admin";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H',
            'D', 'R', 7, 7};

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
        registry.add("app.personalization.guest-carts-per-hour", () -> "100000");
        registry.add("app.personalization.uploads-per-hour", () -> "100000");
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private CategoryRepository categories;

    private record Account(long id, String token) {
    }

    private Account owner;
    private Account customer;
    private Account other;
    private long bear;
    private long areaId;
    private String district;
    private String date;
    private String n;
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Colombo"));

    @BeforeEach
    void setUp() throws Exception {
        owner = account(UserRole.OWNER);
        customer = account(UserRole.CUSTOMER);
        other = account(UserRole.CUSTOMER);
        n = Long.toString(System.nanoTime());
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String product = body(mvc.perform(as(post(ADMIN + "/products"), owner).content("""
                {"categoryId":%d,"name":"Finance Bear %s","shortDescription":"Soft friend",
                 "description":"Soft and huggable.","pricingMode":"FIXED_PRICE","fulfilmentType":"STOCKED",
                 "preparationDays":1,"giftBoxEligible":true,"featured":false,"occasions":["BIRTHDAY"],
                 "variants":[{"color":"Pink","price":"2200.00"}],"customizationFields":[]}
                """.formatted(category, n))).andExpect(status().isCreated()));
        long productId = num(product, "$.id");
        bear = num(product, "$.variants[0].id");
        mvc.perform(as(patch(ADMIN + "/products/" + productId + "/status"), owner)
                .content("{\"status\":\"ACTIVE\"}")).andExpect(status().isOk());
        // opening stock at a known acquisition cost of 400.00
        mvc.perform(as(post(ADMIN + "/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":10,\"reason\":\"OPENING_STOCK\",\"unitCost\":\"400.00\"}"
                        .formatted(bear))).andExpect(status().is2xxSuccessful());
        district = "M7B" + n.substring(n.length() - 7);
        areaId = num(body(mvc.perform(as(post(ADMIN + "/settings/delivery/areas"), owner).content(
                ("{\"name\":\"%s area\",\"district\":\"%s\",\"town\":null,\"deliveryCharge\":\"300.00\","
                        + "\"cakeDeliveryAllowed\":true,\"extraLeadWorkingDays\":0}").formatted(district, district)))
                .andExpect(status().isCreated())), "$.id");
        date = JsonPath.read(body(mvc.perform(get("/api/v1/delivery/availability?areaId=" + areaId + "&variantId="
                + bear)).andExpect(status().isOk())), "$.earliestDate");
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------- customer payments

    @Test
    void bankReceiptIsVerifiedOnceRejectedWithReasonAndPartialPaymentsUpdateTheBalance() throws Exception {
        enableBankTransfer();
        String ref = checkout("BANK_TRANSFER", "fin-bank-" + n); // 2 x 2200 + 300 delivery = 4700.00
        // customer submits a receipt for part of the amount: not paid yet
        String proofId = submitProof(ref, customer, "2000.00", "TRX-" + n, "proof-1-" + n);
        mvc.perform(as(get("/api/v1/orders/" + ref + "/payment"), customer))
                .andExpect(jsonPath("$.status").value("AWAITING_VERIFICATION"))
                .andExpect(jsonPath("$.amountPaid").value("0.00"))
                .andExpect(jsonPath("$.outstanding").value("4700.00"));
        // only the owner may verify, and other customers cannot see the receipt file
        mvc.perform(as(post(ADMIN + "/orders/" + ref + "/payment-proofs/" + proofId + "/verify"), customer)
                .content("{}")).andExpect(status().isForbidden());
        String fileUrl = JsonPath.read(body(mvc.perform(as(get("/api/v1/orders/" + ref + "/payment-proofs"),
                customer))), "$[0].fileUrl");
        mvc.perform(as(get(fileUrl), other)).andExpect(status().isNotFound());
        mvc.perform(as(get(fileUrl), owner)).andExpect(status().isOk());
        // owner queue shows it
        mvc.perform(as(get(ADMIN + "/payments/proofs"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.orderReference == '" + ref + "')].amountReported").value("2000.00"));
        // verify: partial payment; repeating the same verification never adds a second payment
        String verify = ADMIN + "/orders/" + ref + "/payment-proofs/" + proofId + "/verify";
        long first = num(body(mvc.perform(as(post(verify), owner).content("{}")).andExpect(status().isOk())), "$.id");
        long again = num(body(mvc.perform(as(post(verify), owner).content("{}")).andExpect(status().isOk())), "$.id");
        assertThat(again).isEqualTo(first);
        mvc.perform(as(post(verify), owner).content("{\"idempotencyKey\":\"other-key-" + n + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_PROOF_ALREADY_REVIEWED"));
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/payments"), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.summary.amountPaid").value("2000.00"))
                .andExpect(jsonPath("$.summary.outstanding").value("2700.00"))
                .andExpect(jsonPath("$.ledger.length()").value(1))
                .andExpect(jsonPath("$.proofs[0].status").value("VERIFIED"));
        // second receipt: rejection needs a reason, the customer sees it, nothing is paid
        String second = submitProof(ref, customer, "2700.00", "TRX2-" + n, "proof-2-" + n);
        String reject = ADMIN + "/orders/" + ref + "/payment-proofs/" + second + "/reject";
        mvc.perform(as(post(reject), owner).content("{\"reason\":\"  \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REJECTION_REASON_REQUIRED"));
        mvc.perform(as(post(reject), owner).content("{\"reason\":\"Amount not in our account\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary.status").value("PARTIALLY_PAID"));
        mvc.perform(as(post(reject), owner).content("{\"reason\":\"again\"}")).andExpect(status().isConflict());
        mvc.perform(as(get("/api/v1/orders/" + ref + "/payment-proofs"), customer))
                .andExpect(jsonPath("$[0].status").value("REJECTED"))
                .andExpect(jsonPath("$[0].reviewNote").value("Amount not in our account"));
        // owner records the rest by bank transfer; overpayment is refused
        mvc.perform(as(post(ADMIN + "/orders/" + ref + "/payments"), owner).header("Idempotency-Key", "pay-x-" + n)
                .content("{\"method\":\"BANK_TRANSFER\",\"amount\":\"2700.01\",\"receivedOn\":\"" + today + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OUTSTANDING"));
        mvc.perform(as(post(ADMIN + "/orders/" + ref + "/payments"), owner).header("Idempotency-Key", "pay-r-" + n)
                .content("{\"method\":\"BANK_TRANSFER\",\"amount\":\"2700.00\",\"receivedOn\":\"" + today + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(get(ADMIN + "/payments/customers?status=PAID&q=" + ref), owner))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].outstanding").value("0.00"))
                .andExpect(jsonPath("$.content[0].customerName").value("Amaya Silva"));
    }

    @Test
    void refundsAreManualAuditedAndBoundedThenAFullyRefundedOrderCanBeCancelled() throws Exception {
        String ref = checkout("COD", "fin-refund-" + n);
        String pay = ADMIN + "/orders/" + ref + "/payments";
        mvc.perform(as(post(pay), owner).header("Idempotency-Key", "cod-" + n)
                .content("{\"method\":\"COD\",\"amount\":\"4700.00\",\"receivedOn\":\"" + today + "\"}"))
                .andExpect(status().isOk());
        String refunds = ADMIN + "/orders/" + ref + "/refunds";
        mvc.perform(as(post(refunds), owner).header("Idempotency-Key", "ref-0-" + n)
                .content("{\"method\":\"COD\",\"amount\":\"100.00\",\"refundedOn\":\"" + today + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REFUND_REASON_REQUIRED"));
        mvc.perform(as(post(refunds), owner).header("Idempotency-Key", "ref-1-" + n).content(
                "{\"method\":\"COD\",\"amount\":\"4700.01\",\"refundedOn\":\"" + today + "\",\"reason\":\"x\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_PAID"));
        // cancel is refused while money is held
        mvc.perform(as(post(ADMIN + "/orders/" + ref + "/cancel"), owner).content("{\"reason\":\"Customer asked\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_ALREADY_RECORDED"));
        // partial refund: outstanding = due - (payments - refunds)
        String partial = "{\"method\":\"COD\",\"amount\":\"700.00\",\"refundedOn\":\"" + today
                + "\",\"reason\":\"Damaged ribbon\",\"reference\":\"Cash slip 7\"}";
        mvc.perform(as(post(refunds), owner).header("Idempotency-Key", "ref-2-" + n).content(partial))
                .andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("REFUND"))
                .andExpect(jsonPath("$.notes").value("Damaged ribbon"));
        mvc.perform(as(post(refunds), owner).header("Idempotency-Key", "ref-2-" + n).content(partial))
                .andExpect(status().isOk()); // replay: same refund, not a second one
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/payments"), owner))
                .andExpect(jsonPath("$.totalPayments").value("4700.00"))
                .andExpect(jsonPath("$.totalRefunds").value("700.00"))
                .andExpect(jsonPath("$.summary.amountPaid").value("4000.00"))
                .andExpect(jsonPath("$.summary.outstanding").value("700.00"))
                .andExpect(jsonPath("$.summary.status").value("PARTIALLY_PAID"));
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/costing"), owner))
                .andExpect(jsonPath("$.sales.salesValue").value("4000.00"))
                .andExpect(jsonPath("$.sales.refunds").value("700.00"));
        // refund the rest, then the order can be cancelled; its sales value becomes the money kept (zero)
        mvc.perform(as(post(refunds), owner).header("Idempotency-Key", "ref-3-" + n).content(
                "{\"method\":\"COD\",\"amount\":\"4000.00\",\"refundedOn\":\"" + today + "\",\"reason\":\"Cancelled\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(post(ADMIN + "/orders/" + ref + "/cancel"), owner).content("{\"reason\":\"Customer asked\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/payments"), owner))
                .andExpect(jsonPath("$.summary.status").value("CANCELLED"))
                .andExpect(jsonPath("$.summary.outstanding").value("0.00"));
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/costing"), owner))
                .andExpect(jsonPath("$.sales.basis").value("RETAINED_PAYMENTS"))
                .andExpect(jsonPath("$.sales.salesValue").value("0.00"))
                .andExpect(jsonPath("$.estimated.marginPercent").doesNotExist());
    }

    // ---------------------------------------------------------------- order costing and profit

    @Test
    void costingSeparatesEstimatedAndActualAndNeverInventsTheCourierCost() throws Exception {
        String ref = checkout("COD", "fin-cost-" + n); // sales 4700.00, 2 bears reserved at average 400.00
        String costing = ADMIN + "/orders/" + ref + "/costing";
        mvc.perform(as(get(costing), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.sales.salesValue").value("4700.00"))
                .andExpect(jsonPath("$.components[0].component").value("GOODS"))
                .andExpect(jsonPath("$.components[0].status").value("ESTIMATED"))
                .andExpect(jsonPath("$.components[0].estimated").value("800.00"))
                .andExpect(jsonPath("$.components[0].actual").doesNotExist())
                .andExpect(jsonPath("$.components[2].component").value("COURIER"))
                .andExpect(jsonPath("$.components[2].status").value("NOT_RECORDED"))
                .andExpect(jsonPath("$.components[2].estimated").doesNotExist())
                .andExpect(jsonPath("$.estimated.totalCost").value("800.00"))
                .andExpect(jsonPath("$.estimated.profit").value("3900.00"))
                .andExpect(jsonPath("$.estimated.marginPercent").value("82.98"))
                .andExpect(jsonPath("$.actualComplete").value(false))
                .andExpect(jsonPath("$.actual.profit").doesNotExist());
        // customers never see costing
        mvc.perform(as(get(costing), customer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/me/orders/" + ref), customer)).andExpect(status().isOk());

        // dispatch issues stock: the cost snapshot is kept even if the average changes later
        for (String s : List.of("PREPARING", "READY_FOR_DISPATCH", "DISPATCHED")) {
            mvc.perform(as(patch(ADMIN + "/orders/" + ref + "/status"), owner).content("{\"status\":\"" + s + "\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(as(post(ADMIN + "/inventory/adjustments"), owner).content(
                "{\"variantId\":%d,\"quantityChange\":10,\"reason\":\"OPENING_STOCK\",\"unitCost\":\"1000.00\"}"
                        .formatted(bear))).andExpect(status().is2xxSuccessful());
        // outsourced job with an actual cost (Module 5) and an order-linked direct expense
        long provider = num(body(mvc.perform(as(post(ADMIN + "/service-providers"), owner).content(
                "{\"name\":\"Wrap Studio %s\",\"serviceType\":\"OTHER\",\"phone\":\"+94 77 000 0000\",\"defaultLeadDays\":1}"
                        .formatted(n))).andExpect(status().isCreated())), "$.id");
        String job = body(mvc.perform(as(post(ADMIN + "/jobs"), owner).content("""
                {"orderReference":"%s","jobType":"OTHER_CUSTOMIZATION","title":"Gift wrap","providerId":%d,
                 "dueDate":"%s","estimatedCost":"250.00"}""".formatted(ref, provider, date))));
        long jobId = num(job, "$.job.id");
        mvc.perform(as(patch(ADMIN + "/jobs/" + jobId), owner).content("{\"actualCost\":\"260.00\"}"))
                .andExpect(status().isOk());
        long categoryId = packagingCategory();
        mvc.perform(as(post(ADMIN + "/expenses"), owner).header("Idempotency-Key", "exp-cost-" + n).content("""
                {"expenseDate":"%s","categoryId":%d,"payee":"Ribbon shop","amount":"150.00",
                 "paymentMethod":"CASH","orderReference":"%s"}""".formatted(today, categoryId, ref)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.expense.kind").value("DIRECT_ORDER_COST"));
        mvc.perform(as(get(costing), owner))
                .andExpect(jsonPath("$.components[0].status").value("ACTUAL"))
                .andExpect(jsonPath("$.components[0].actual").value("800.00"))
                .andExpect(jsonPath("$.goods[0].basis").value("ISSUED_SNAPSHOT"))
                .andExpect(jsonPath("$.goods[0].unitCost").value("400.00"))
                .andExpect(jsonPath("$.components[1].actual").value("260.00"))
                .andExpect(jsonPath("$.components[3].actual").value("150.00"))
                .andExpect(jsonPath("$.actualComplete").value(false))
                .andExpect(jsonPath("$.missing[0]").value(org.hamcrest.Matchers.containsString("courier")));

        // COD collected by the courier, which kept a 350.00 fee: that fee is the actual courier cost
        mvc.perform(as(post(ADMIN + "/orders/" + ref + "/payments/remittance"), owner)
                .header("Idempotency-Key", "remit-" + n).content("""
                        {"amountCollected":"4700.00","courierFee":"350.00","courierName":"Sample Courier",
                         "receivedOn":"%s","reference":"RM-1"}""".formatted(today)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.channel").value("COURIER_REMITTANCE"))
                .andExpect(jsonPath("$.courierFee").value("350.00"));
        // total direct costs 800 + 260 + 350 + 150 = 1560; profit 3140; margin 66.81
        mvc.perform(as(get(costing), owner))
                .andExpect(jsonPath("$.components[2].status").value("ACTUAL"))
                .andExpect(jsonPath("$.actualComplete").value(true))
                .andExpect(jsonPath("$.actual.totalCost").value("1560.00"))
                .andExpect(jsonPath("$.actual.profit").value("3140.00"))
                .andExpect(jsonPath("$.actual.marginPercent").value("66.81"))
                .andExpect(jsonPath("$.estimated.profit").value("3140.00"));
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/payments"), owner))
                .andExpect(jsonPath("$.summary.status").value("PAID"));
        // summary: order-linked expense is not a general expense; profit totals cover this order
        mvc.perform(as(get(ADMIN + "/finance/summary?from=" + today + "&to=" + today), owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expenses.directOrderCosts").value(
                        org.hamcrest.Matchers.not("0.00")))
                .andExpect(jsonPath("$.orderProfit.completeOrders").isNumber())
                .andExpect(jsonPath("$.notes[1]").value(org.hamcrest.Matchers.containsString("not business net")));
        mvc.perform(as(get(ADMIN + "/finance/summary"), customer)).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- supplier and provider payments

    @Test
    void supplierPaymentsArePartialIdempotentVoidableAndVisibleToPurchases() throws Exception {
        long supplier = num(body(mvc.perform(as(post(ADMIN + "/suppliers"), owner).content(
                "{\"name\":\"Toy Wholesale %s\",\"contactPerson\":\"A\",\"phone\":\"+94 77 000 0000\",\"supplierType\":\"Teddy bear wholesaler\"}"
                        .formatted(n))).andExpect(status().isCreated())), "$.id");
        long purchase = num(body(mvc.perform(as(post(ADMIN + "/purchases"), owner).content(
                "{\"supplierId\":%d,\"purchaseDate\":\"%s\",\"items\":[{\"variantId\":%d,\"quantity\":4,\"unitCost\":\"500.00\"}]}"
                        .formatted(supplier, today, bear))).andExpect(status().isCreated())), "$.id");
        String pay = ADMIN + "/payables/suppliers/" + purchase + "/payments";
        String body = "{\"amount\":\"1500.00\",\"paidOn\":\"" + today + "\",\"method\":\"BANK_TRANSFER\"}";
        long paymentId = num(body(mvc.perform(as(post(pay), owner).header("Idempotency-Key", "sup-1-" + n)
                .content(body)).andExpect(status().isCreated())), "$.id");
        mvc.perform(as(post(pay), owner).header("Idempotency-Key", "sup-1-" + n).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(paymentId));
        mvc.perform(as(post(pay), owner).header("Idempotency-Key", "sup-2-" + n)
                .content("{\"amount\":\"500.01\",\"paidOn\":\"" + today + "\",\"method\":\"CASH\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OUTSTANDING"));
        mvc.perform(as(get(ADMIN + "/payables/suppliers/" + purchase), owner))
                .andExpect(jsonPath("$.payable.amountDue").value("2000.00"))
                .andExpect(jsonPath("$.payable.paid").value("1500.00"))
                .andExpect(jsonPath("$.payable.outstanding").value("500.00"))
                .andExpect(jsonPath("$.payable.status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.payments.length()").value(1));
        // Module 6 purchase screen shows Module 7 figures
        mvc.perform(as(get(ADMIN + "/purchases/" + purchase), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.payment.outstandingAmount").value("500.00"));
        mvc.perform(as(post(ADMIN + "/payables/payments/" + paymentId + "/void"), owner).content("{\"reason\":\"\"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(as(post(ADMIN + "/payables/payments/" + paymentId + "/void"), owner)
                .content("{\"reason\":\"Entered twice\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOIDED"));
        mvc.perform(as(get(ADMIN + "/payables/suppliers?status=NOT_PAID&q=Toy Wholesale " + n), owner))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].outstanding").value("2000.00"));
        mvc.perform(as(post(pay), owner).header("Idempotency-Key", "sup-3-" + n).content(body))
                .andExpect(status().isCreated());
        mvc.perform(as(get(ADMIN + "/payables/suppliers"), customer)).andExpect(status().isForbidden());
    }

    @Test
    void providerIsPaidOnlyAfterTheJobActualCostIsRecorded() throws Exception {
        String ref = checkout("COD", "fin-prov-" + n);
        long provider = num(body(mvc.perform(as(post(ADMIN + "/service-providers"), owner).content(
                "{\"name\":\"Cake Lab %s\",\"serviceType\":\"CAKE_PREPARATION\",\"phone\":\"+94 77 000 0000\",\"defaultLeadDays\":2}"
                        .formatted(n))).andExpect(status().isCreated())), "$.id");
        long jobId = num(body(mvc.perform(as(post(ADMIN + "/jobs"), owner).content("""
                {"orderReference":"%s","jobType":"CAKE_PREPARATION","providerId":%d,"dueDate":"%s",
                 "estimatedCost":"2200.00","description":"Chocolate cake"}""".formatted(ref, provider, date)))),
                "$.job.id");
        String pay = ADMIN + "/payables/providers/" + jobId + "/payments";
        String body = "{\"amount\":\"1000.00\",\"paidOn\":\"" + today + "\",\"method\":\"CASH\"}";
        mvc.perform(as(post(pay), owner).header("Idempotency-Key", "prov-1-" + n).content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("JOB_COST_NOT_RECORDED"));
        mvc.perform(as(patch(ADMIN + "/jobs/" + jobId), owner).content("{\"actualCost\":\"2100.00\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(post(pay), owner).header("Idempotency-Key", "prov-2-" + n).content(body))
                .andExpect(status().isCreated());
        mvc.perform(as(get(ADMIN + "/payables/providers?q=" + ref), owner))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].payeeName").value("Cake Lab " + n))
                .andExpect(jsonPath("$[0].status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$[0].outstanding").value("1100.00"));
        // the provider payment is shown next to the job cost, never added to costs a second time
        mvc.perform(as(get(ADMIN + "/orders/" + ref + "/costing"), owner))
                .andExpect(jsonPath("$.jobs[0].paidToProvider").value("1000.00"))
                .andExpect(jsonPath("$.components[1].actual").value("2100.00"));
    }

    // ---------------------------------------------------------------- expenses

    @Test
    void expensesWarnOnDuplicatesKeepCorrectionHistoryAndVoidWithReason() throws Exception {
        long categoryId = packagingCategory();
        String json = """
                {"expenseDate":"%s","categoryId":%d,"payee":"Paper House %s","amount":"1250.50",
                 "paymentMethod":"CASH","externalReference":"INV-77","notes":"Gift boxes"}"""
                .formatted(today, categoryId, n);
        String created = body(mvc.perform(as(post(ADMIN + "/expenses"), owner).header("Idempotency-Key", "e1-" + n)
                .content(json)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.expense.reference").value(org.hamcrest.Matchers.startsWith("EXP-")))
                .andExpect(jsonPath("$.expense.kind").value("GENERAL")));
        long id = num(created, "$.expense.id");
        mvc.perform(as(post(ADMIN + "/expenses"), owner).header("Idempotency-Key", "e1-" + n).content(json))
                .andExpect(jsonPath("$.expense.id").value(id)); // replay
        mvc.perform(as(post(ADMIN + "/expenses"), owner).header("Idempotency-Key", "e2-" + n).content(json))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_EXPENSE_SUSPECTED"));
        mvc.perform(as(post(ADMIN + "/expenses"), owner).header("Idempotency-Key", "e3-" + n)
                .content(json.replace("\"notes\"", "\"confirmDuplicate\":true,\"notes\""))).andExpect(status().isCreated());
        // correction needs a reason and the right version
        String edit = json.replace("1250.50", "1205.50").replace("}", ",\"reason\":\"Typo in amount\",\"version\":"
                + num(created, "$.expense.version") + "}");
        mvc.perform(as(patch(ADMIN + "/expenses/" + id), owner).content(json.replace("1250.50", "1205.50")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CORRECTION_REASON_REQUIRED"));
        mvc.perform(as(patch(ADMIN + "/expenses/" + id), owner).content(edit)).andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.amount").value("1205.50"))
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[0].snapshot.amount").value("1250.50"))
                .andExpect(jsonPath("$.history[1].reason").value("Typo in amount"));
        mvc.perform(as(patch(ADMIN + "/expenses/" + id), owner).content(edit)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_DATA"));
        // private receipt attachment
        mvc.perform(multipart(ADMIN + "/expenses/" + id + "/receipt")
                .file(new MockMultipartFile("file", "invoice.png", "image/png", PNG))
                .header("Authorization", "Bearer " + owner.token()).header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expense.receiptName").value("invoice.png"))
                .andExpect(jsonPath("$.history[2].action").value("RECEIPT_ATTACHED"));
        // void with reason: excluded from totals, kept in history
        mvc.perform(as(post(ADMIN + "/expenses/" + id + "/void"), owner).content("{\"reason\":\"\"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(as(post(ADMIN + "/expenses/" + id + "/void"), owner).content("{\"reason\":\"Returned goods\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expense.status").value("VOIDED"));
        mvc.perform(as(patch(ADMIN + "/expenses/" + id), owner).content(edit.replace("\"version\":", "\"v\":")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXPENSE_VOIDED"));
        mvc.perform(as(get(ADMIN + "/expenses?q=Paper House " + n), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.activeTotal").value("1250.50"));
        mvc.perform(as(get(ADMIN + "/expenses?status=VOIDED&q=Paper House " + n), owner))
                .andExpect(jsonPath("$.page.content[0].voidReason").value("Returned goods"));
        // categories: names unique, hidden not deleted; owner only
        mvc.perform(as(post(ADMIN + "/expense-categories"), owner).content("{\"name\":\"packaging MATERIALS\"}"))
                .andExpect(status().isConflict());
        long cat = num(body(mvc.perform(as(post(ADMIN + "/expense-categories"), owner)
                .content("{\"name\":\"Stall fees " + n + "\"}")).andExpect(status().isCreated())), "$.id");
        mvc.perform(as(patch(ADMIN + "/expense-categories/" + cat), owner).content("{\"active\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(as(post(ADMIN + "/expenses"), owner).header("Idempotency-Key", "e4-" + n).content(
                json.replace("\"categoryId\":" + categoryId, "\"categoryId\":" + cat)))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("CATEGORY_INACTIVE"));
        mvc.perform(as(get(ADMIN + "/expenses"), customer)).andExpect(status().isForbidden());
        mvc.perform(as(get(ADMIN + "/expense-categories"), customer)).andExpect(status().isForbidden());
    }

    @Test
    void dashboardShowsRealFinanceFigures() throws Exception {
        checkout("COD", "fin-dash-" + n);
        mvc.perform(as(get(ADMIN + "/dashboard?from=" + today + "&to=" + today), owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.finance.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.finance.data.salesRevenue").isString())
                .andExpect(jsonPath("$.finance.data.dailySales[0].date").value(today.toString()));
    }

    // ---------------------------------------------------------------- helpers

    private String checkout(String method, String key) throws Exception {
        mvc.perform(as(post("/api/v1/cart/items"), customer).content("{\"variantId\":%d,\"quantity\":2}"
                .formatted(bear))).andExpect(status().isOk());
        long revision = num(body(mvc.perform(as(get("/api/v1/cart/checkout-draft"), customer))
                .andExpect(status().isOk())), "$.cartRevision");
        String json = """
                {"cartRevision":%d,
                 "customer":{"fullName":"Amaya Silva","phone":"+94 77 123 4567","email":"amaya@example.com"},
                 "recipient":{"sameAsCustomer":false,"name":"Nimali","phone":"+94 77 765 4321","giftMessage":null},
                 "delivery":{"address":{"addressLine1":"12 Sample Lane","city":"Maho","district":"%s"},
                             "areaId":%d,"date":"%s","instructions":null},
                 "paymentMethod":"%s","expectedStandardSubtotal":"4400.00","acceptPolicies":true}
                """.formatted(revision, district, areaId, date, method);
        return JsonPath.read(body(mvc.perform(as(post("/api/v1/orders"), customer).header("Idempotency-Key", key)
                .content(json)).andExpect(status().isCreated())), "$.standardOrder.reference");
    }

    private String submitProof(String ref, Account who, String amount, String reference, String key)
            throws Exception {
        String result = body(mvc.perform(multipart("/api/v1/orders/" + ref + "/payment-proofs")
                .file(new MockMultipartFile("file", "receipt.png", "image/png", PNG))
                .param("amountTransferred", amount).param("transactionReference", reference)
                .param("paymentDate", today.toString()).header("Idempotency-Key", key)
                .header("Authorization", "Bearer " + who.token()).header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isCreated()));
        return JsonPath.read(result, "$.id");
    }

    private void enableBankTransfer() throws Exception {
        String settings = body(mvc.perform(as(get(ADMIN + "/settings/payments"), owner)));
        mvc.perform(as(patch(ADMIN + "/settings/payments"), owner).content("""
                {"bankTransferEnabled":true,"bankName":"Test Bank","branch":"Test Branch",
                 "accountHolder":"Test Holder","accountNumber":"1234 5678 9012","version":%d}
                """.formatted(num(settings, "$.version")))).andExpect(status().isOk());
    }

    private long packagingCategory() throws Exception {
        String list = body(mvc.perform(as(get(ADMIN + "/expense-categories"), owner)).andExpect(status().isOk()));
        List<Number> ids = JsonPath.read(list, "$[?(@.name == 'Packaging materials')].id");
        return ids.get(0).longValue();
    }

    private Account account(UserRole role) throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        String email = role.name().toLowerCase() + suffix + "@m7b.apgift.local";
        String phone = "+9471" + "%07d".formatted(Long.parseLong(suffix));
        User user = users.saveAndFlush(new User("Test " + role, email, phone, encoder.encode(PASSWORD), role));
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Account(user.getId(), JsonPath.read(body, "$.accessToken"));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, Account a) {
        return b.header("X-Requested-With", "XMLHttpRequest").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + a.token());
    }

    private static String body(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString();
    }

    private static long num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }
}
