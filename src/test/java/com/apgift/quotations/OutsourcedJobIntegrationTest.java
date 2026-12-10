package com.apgift.quotations;

import static com.apgift.quotations.QuotationTestSupport.Account;
import static com.apgift.quotations.QuotationTestSupport.area;
import static com.apgift.quotations.QuotationTestSupport.as;
import static com.apgift.quotations.QuotationTestSupport.body;
import static com.apgift.quotations.QuotationTestSupport.customRequest;
import static com.apgift.quotations.QuotationTestSupport.earliestDate;
import static com.apgift.quotations.QuotationTestSupport.num;
import static com.apgift.quotations.QuotationTestSupport.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.orders.api.OrderQueryService;
import com.apgift.quotations.api.OutsourcedCostService;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Outsourced jobs, service providers, the printing design gate and the Module 7 cost contract (rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = QuotationTestSupport.LOCAL_ONLY)
class OutsourcedJobIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        QuotationTestSupport.register(registry);
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private OutsourcedCostService costs;
    @Autowired
    private OrderQueryService orders;
    @Autowired
    private JdbcTemplate jdbc;

    private Account owner;
    private Account customer;
    private String ref;
    private String date;
    private String n;

    @BeforeEach
    void setUp() throws Exception {
        owner = QuotationTestSupport.account(mvc, users, encoder, UserRole.OWNER);
        customer = QuotationTestSupport.account(mvc, users, encoder, UserRole.CUSTOMER);
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        n = Long.toString(System.nanoTime());
        long mug = product(mvc, owner, category, "Job Mug " + n, "FIXED_PRICE", "MADE_TO_ORDER",
                "[{\"color\":\"White\",\"price\":\"1200.00\"}]",
                "[{\"key\":\"name\",\"label\":\"Name to print\",\"type\":\"TEXT\",\"required\":true,\"maxLength\":20}]")[0];
        String district = "M5Jobs" + n.substring(n.length() - 6);
        long areaId = area(mvc, owner, district, "300.00");
        date = earliestDate(mvc, areaId, mug);
        ref = customRequest(mvc, customer, mug, 1, district, areaId, date, "key-job-" + n);
    }

    private long provider(String name, String type) throws Exception {
        return num(body(mvc.perform(as(post("/api/v1/admin/service-providers"), owner).content(
                "{\"name\":\"%s\",\"serviceType\":\"%s\",\"phone\":\"+94 77 000 0000\",\"defaultLeadDays\":2}"
                        .formatted(name, type))).andExpect(status().isCreated())), "$.id");
    }

    private String createJob(String json) throws Exception {
        return body(mvc.perform(as(post("/api/v1/admin/jobs"), owner).content(json)));
    }

    private org.springframework.test.web.servlet.ResultActions patchJob(long id, String json) throws Exception {
        return mvc.perform(as(patch("/api/v1/admin/jobs/" + id), owner).content(json));
    }

    private void confirmOrderByQuotation() throws Exception {
        long q = num(body(mvc.perform(as(post("/api/v1/admin/orders/" + ref + "/quotations"), owner))
                .andExpect(status().isCreated())), "$.id");
        mvc.perform(as(post("/api/v1/admin/quotations/" + q + "/send"), owner)).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/quotations/" + q + "/decision"), customer)
                .content("{\"decision\":\"ACCEPTED\",\"versionNumber\":1}")).andExpect(status().isOk());
    }

    @Test
    void providersAreManagedWithoutAccountsAndNamesAreUnique() throws Exception {
        long id = provider("Sample Print Studio " + n, "MUG_PRINTING");
        mvc.perform(as(post("/api/v1/admin/service-providers"), owner)
                        .content("{\"name\":\"sample print studio " + n + "\",\"serviceType\":\"MUG_PRINTING\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROVIDER_NAME_TAKEN"));
        mvc.perform(as(patch("/api/v1/admin/service-providers/" + id), owner).content(
                        "{\"name\":\"Sample Print Studio " + n + "\",\"serviceType\":\"MUG_PRINTING\",\"active\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(as(get("/api/v1/admin/service-providers?active=false&q=" + n), owner))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(as(get("/api/v1/admin/service-providers"), customer)).andExpect(status().isForbidden());
        // inactive providers cannot take new jobs
        mvc.perform(as(post("/api/v1/admin/jobs"), owner).content("""
                {"orderReference":"%s","orderItemReference":"%s/1","jobType":"MUG_PRINTING","providerId":%d,
                 "dueDate":"%s"}""".formatted(ref, ref, id, date)))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("PROVIDER_INACTIVE"));
    }

    @Test
    void mugPrintingWaitsForConfirmationAndTheApprovedCurrentDesign() throws Exception {
        long printer = provider("Print House " + n, "MUG_PRINTING");
        mvc.perform(as(post("/api/v1/admin/jobs"), owner).content("""
                {"orderReference":"%s","jobType":"MUG_PRINTING","providerId":%d,"dueDate":"%s"}"""
                .formatted(ref, printer, date))).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ORDER_ITEM_REQUIRED"));
        mvc.perform(as(post("/api/v1/admin/jobs"), owner).content("""
                {"orderReference":"%s","orderItemReference":"%s/1","jobType":"MUG_PRINTING","dueDate":"%s"}"""
                .formatted(ref, ref, date))).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PROVIDER_REQUIRED"));
        mvc.perform(as(post("/api/v1/admin/jobs"), owner).content("""
                {"orderReference":"%s","orderItemReference":"%s/1","jobType":"MUG_PRINTING","providerId":%d,
                 "dueDate":"%s"}""".formatted(ref, ref, printer, LocalDate.parse(date).plusDays(3))))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("DUE_AFTER_DELIVERY"));
        String created = createJob("""
                {"orderReference":"%s","orderItemReference":"%s/1","jobType":"MUG_PRINTING","providerId":%d,
                 "dueDate":"%s","estimatedCost":"650.00"}""".formatted(ref, ref, printer, date));
        long print = num(created, "$.job.id");
        assertThat((String) JsonPath.read(created, "$.job.reference")).matches("JOB-\\d{4}-\\d{3,}");
        assertThat((String) JsonPath.read(created, "$.job.displayStatus")).isEqualTo("AWAITING_DESIGN_APPROVAL");
        assertThat((Boolean) JsonPath.read(created, "$.job.designApprovalRequired")).isTrue();
        assertThat((String) JsonPath.read(created, "$.startBlockedReason")).contains("not confirmed");
        // internal design work may start before confirmation; printing may not
        long design = num(createJob("""
                {"orderReference":"%s","orderItemReference":"%s/1","jobType":"MUG_DESIGN","dueDate":"%s"}"""
                .formatted(ref, ref, date)), "$.job.id");
        patchJob(design, "{\"status\":\"IN_PROGRESS\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.job.status").value("IN_PROGRESS"));
        patchJob(print, "{\"status\":\"IN_PROGRESS\"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_CONFIRMED"));
        confirmOrderByQuotation();
        patchJob(print, "{\"status\":\"IN_PROGRESS\"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DESIGN_APPROVAL_REQUIRED"));
        String designId = JsonPath.read(body(mvc.perform(as(get("/api/v1/admin/orders/" + ref), owner))),
                "$.order.designs[0].designId");
        QuotationTestSupport.uploadAndApproveDesign(mvc, owner, customer, designId);
        patchJob(print, "{\"status\":\"IN_PROGRESS\",\"note\":\"Sent v1 to printer\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.printingDesignVersion").value(1))
                .andExpect(jsonPath("$.history.length()").value(2));
        // actual cost is recorded once
        patchJob(print, "{\"actualCost\":\"640.00\",\"status\":\"COMPLETED\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.job.actualCost").value("640.00"));
        patchJob(print, "{\"actualCost\":\"700.00\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTUAL_COST_ALREADY_RECORDED"));
        patchJob(print, "{\"dueDate\":\"%s\"}".formatted(date)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("JOB_CLOSED"));
        jdbc.execute("savepoint m5_cost");
        assertThatThrownBy(() -> jdbc.update("update outsourced_jobs set actual_cost = 1 where id = ?", print))
                .hasMessageContaining("already recorded");
        jdbc.execute("rollback to savepoint m5_cost");
        // Module 7 cost contract
        long orderId = orders.requireByReference(ref).orderId();
        var c = costs.costsForOrder(orderId);
        assertThat(c.actualTotal()).isEqualByComparingTo(new BigDecimal("640.00"));
        assertThat(c.jobs()).hasSize(2);
        assertThat(c.jobsWithoutActual()).isEqualTo(1);
        assertThat(c.jobs().get(0).providerName()).isEqualTo("Print House " + n);
    }

    @Test
    void cakeJobsNeedAProviderAndJobsAreListedWithSummaryAndFilters() throws Exception {
        long cakes = provider("Sample Cake Studio " + n, "CAKE_PREPARATION");
        long printer = provider("Sample Printer " + n, "MUG_PRINTING");
        mvc.perform(as(post("/api/v1/admin/jobs"), owner).content("""
                {"orderReference":"%s","jobType":"CAKE_PREPARATION","dueDate":"%s"}""".formatted(ref, date)))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("PROVIDER_REQUIRED"));
        mvc.perform(as(post("/api/v1/admin/jobs"), owner).content("""
                {"orderReference":"%s","jobType":"CAKE_PREPARATION","providerId":%d,"dueDate":"%s"}"""
                .formatted(ref, printer, date)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PROVIDER_SERVICE_TYPE_MISMATCH"));
        long cake = num(createJob("""
                {"orderReference":"%s","jobType":"CAKE_PREPARATION","providerId":%d,"dueDate":"%s",
                 "estimatedCost":"2200.00","description":"Chocolate cake, 1 kg"}""".formatted(ref, cakes, date)),
                "$.job.id");
        patchJob(cake, "{\"providerId\":%d}".formatted(printer))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PROVIDER_SERVICE_TYPE_MISMATCH"));
        long bouquet = num(createJob("""
                {"orderReference":"%s","jobType":"FLOWER_PREPARATION","title":"Rose bouquet","dueDate":"%s",
                 "estimatedCost":"300.00"}""".formatted(ref, date)), "$.job.id");
        String list = body(mvc.perform(as(get("/api/v1/admin/jobs?orderReference=" + ref), owner))
                .andExpect(status().isOk()));
        assertThat((Integer) JsonPath.read(list, "$.totalElements")).isEqualTo(2);
        assertThat((Boolean) JsonPath.read(list, "$.content[1].internal")).isTrue();
        mvc.perform(as(get("/api/v1/admin/jobs?type=CAKE_PREPARATION&q=" + ref), owner))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].provider.name").value("Sample Cake Studio " + n));
        patchJob(bouquet, "{\"status\":\"CANCELLED\",\"note\":\"Customer removed bouquet\"}")
                .andExpect(status().isOk());
        patchJob(bouquet, "{\"status\":\"IN_PROGRESS\"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("JOB_TRANSITION_NOT_ALLOWED"));
        patchJob(cake, "{\"estimatedCost\":\"2100.00\",\"version\":999}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_DATA"));
        patchJob(cake, "{\"estimatedCost\":\"2100.00\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.job.estimatedCost").value("2100.00"));
        var c = costs.costsForOrder(orders.requireByReference(ref).orderId());
        assertThat(c.estimatedOpenTotal()).isEqualByComparingTo(new BigDecimal("2100.00"));
        assertThat(costs.provider(cakes)).isPresent();
    }
}
