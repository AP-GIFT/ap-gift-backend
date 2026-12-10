package com.apgift.personalization;

import static com.apgift.personalization.PersonalizationTestSupport.as;
import static com.apgift.personalization.PersonalizationTestSupport.cartCookie;
import static com.apgift.personalization.PersonalizationTestSupport.guest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.common.exception.ApiException;
import com.apgift.personalization.PersonalizationTestSupport.Account;
import com.apgift.personalization.design.DesignApprovalService;
import com.apgift.personalization.design.DesignDtos.DesignSummary;
import com.jayway.jsonpath.JsonPath;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Design version rules and bulk inquiries on an isolated local PostgreSQL database (rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = PersonalizationTestSupport.LOCAL_ONLY)
class DesignAndInquiryIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PersonalizationTestSupport.register(registry);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private DesignApprovalService designs;
    @Autowired
    private CategoryRepository categories;

    private Account owner;
    private Account customer;
    private Account stranger;

    @BeforeEach
    void setUp() throws Exception {
        owner = PersonalizationTestSupport.account(mockMvc, users, encoder, UserRole.OWNER);
        customer = PersonalizationTestSupport.account(mockMvc, users, encoder, UserRole.CUSTOMER);
        stranger = PersonalizationTestSupport.account(mockMvc, users, encoder, UserRole.CUSTOMER);
    }

    private MvcResult upload(String id, String note) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/admin/designs/" + id + "/versions");
        request.file(new MockMultipartFile("file", "mug-v.png", "image/png", PersonalizationTestSupport.PNG));
        if (note != null) {
            request.param("note", note);
        }
        return mockMvc.perform(request.header("Authorization", "Bearer " + owner.token())).andReturn();
    }

    @Test
    void designVersionsDecisionsAndHistory() throws Exception {
        String ref = "AP-TEST-" + System.nanoTime() + "/1";
        DesignSummary opened = designs.open(DesignApprovalService.SUBJECT_ORDER_ITEM, ref, customer.id(),
                "Customized Printed Mug", "Pink floral birthday design with the name Amaya.");
        assertThat(designs.open(DesignApprovalService.SUBJECT_ORDER_ITEM, ref, customer.id(), "Customized Printed Mug",
                null).id()).isEqualTo(opened.id()); // idempotent
        assertThatThrownBy(() -> designs.open(DesignApprovalService.SUBJECT_ORDER_ITEM, ref, stranger.id(), "Mug",
                null)).isInstanceOf(ApiException.class);
        String id = opened.id().toString();
        String me = "/api/v1/me/designs/" + id;

        // nothing to approve before the owner uploads; other customers cannot see it
        mockMvc.perform(as(post(me + "/versions/1/approve"), customer.token()))
                .andExpect(jsonPath("$.code").value("DESIGN_VERSION_NOT_CURRENT"));
        mockMvc.perform(as(get(me), stranger.token())).andExpect(status().isNotFound());
        mockMvc.perform(as(get(me), owner.token())).andExpect(status().isForbidden());
        mockMvc.perform(as(get("/api/v1/admin/designs/" + id), customer.token())).andExpect(status().isForbidden());

        assertThat(upload(id, "Please check the spelling of Amaya.").getResponse().getStatus()).isEqualTo(201);
        mockMvc.perform(as(get(me), customer.token())).andExpect(jsonPath("$.status").value("AWAITING_CUSTOMER"))
                .andExpect(jsonPath("$.canDecide").value(true))
                .andExpect(jsonPath("$.versions[0].feedback[0].kind").value("OWNER_NOTE"));
        mockMvc.perform(as(get(me + "/versions/1/file"), customer.token())).andExpect(status().isOk());
        mockMvc.perform(as(get(me + "/versions/1/file"), stranger.token())).andExpect(status().isNotFound());
        mockMvc.perform(as(post(me + "/versions/1/approve"), stranger.token())).andExpect(status().isNotFound());

        mockMvc.perform(as(post(me + "/versions/1/request-changes"), customer.token()).content("{\"message\":\"\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(as(post(me + "/versions/1/request-changes"), customer.token())
                .content("{\"message\":\"Please make Amaya larger and centre the birthday message.\"}"))
                .andExpect(jsonPath("$.status").value("CHANGES_REQUESTED"))
                .andExpect(jsonPath("$.versions[0].status").value("CHANGES_REQUESTED"));
        mockMvc.perform(as(post(me + "/versions/1/approve"), customer.token()))
                .andExpect(jsonPath("$.code").value("DESIGN_NOT_AWAITING_DECISION"));

        upload(id, null);
        mockMvc.perform(as(post(me + "/versions/1/approve"), customer.token()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DESIGN_VERSION_NOT_CURRENT"));
        String dashboard = mockMvc.perform(as(get("/api/v1/admin/dashboard"), owner.token()))
                .andReturn().getResponse().getContentAsString();
        assertThat(((Number) JsonPath.read(dashboard, "$.designApprovals.data.pendingDesignApprovals")).longValue())
                .isGreaterThanOrEqualTo(1);
        mockMvc.perform(as(post(me + "/versions/2/approve"), customer.token()).content("{\"comment\":\"Lovely\"}"))
                .andExpect(jsonPath("$.status").value("APPROVED")).andExpect(jsonPath("$.approvedVersion").value(2))
                .andExpect(jsonPath("$.versions[0].status").value("SUPERSEDED"))
                .andExpect(jsonPath("$.versions[0].feedback[1].message")
                        .value("Please make Amaya larger and centre the birthday message."))
                .andExpect(jsonPath("$.versions[1].status").value("APPROVED"))
                .andExpect(jsonPath("$.canDecide").value(false));
        assertThat(designs.isApproved(DesignApprovalService.SUBJECT_ORDER_ITEM, ref)).isTrue();

        MvcResult afterApproval = upload(id, "late");
        assertThat(afterApproval.getResponse().getStatus()).isEqualTo(409);
        assertThat(afterApproval.getResponse().getContentAsString()).contains("DESIGN_ALREADY_APPROVED");
        mockMvc.perform(as(get("/api/v1/me/designs"), customer.token())).andExpect(jsonPath("$[0].status").value("APPROVED"));
        mockMvc.perform(as(get("/api/v1/me/designs"), stranger.token())).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void bulkInquiryDraftsNeedLoginToSubmit() throws Exception {
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        mockMvc.perform(guest(get("/api/v1/bulk-inquiries/rules"), null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.sundayDeliveries").value(false));
        LocalDate date = LocalDate.now(ZoneId.of("Asia/Colombo")).plusDays(10);
        if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.plusDays(1);
        }
        MvcResult created = mockMvc.perform(guest(post("/api/v1/bulk-inquiries"), null).content("""
                {"organizationName":"Example School Events Team","contactEmail":"events@example.com",
                 "contactPhone":"077 123 4567","categoryId":%d,"requestedProducts":"Graduation Hello Kitty",
                 "quantity":5,"preferredDate":"%s","deliveryArea":"Colombo","budget":"50000.00"}
                """.formatted(category, date))).andExpect(status().isCreated()).andReturn();
        String token = cartCookie(created);
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        assertThat(JsonPath.<String>read(created.getResponse().getContentAsString(), "$.contactPhone"))
                .isEqualTo("+94771234567");

        mockMvc.perform(guest(post("/api/v1/bulk-inquiries/" + id + "/submit"), token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
        mockMvc.perform(guest(get("/api/v1/bulk-inquiries/" + id), null)).andExpect(status().isNotFound());
        mockMvc.perform(guest(put("/api/v1/bulk-inquiries/" + id), token).content("{\"contactPhone\":\"123\"}"))
                .andExpect(jsonPath("$.code").value("INVALID_PHONE"));

        // after login the draft follows the customer; too-small quantities are refused
        mockMvc.perform(as(post("/api/v1/cart/merge"), customer.token()).cookie(new jakarta.servlet.http.Cookie(
                "apg_cart", token))).andExpect(status().isOk());
        mockMvc.perform(as(post("/api/v1/bulk-inquiries/" + id + "/submit"), customer.token()))
                .andExpect(jsonPath("$.code").value("BULK_QUANTITY_TOO_LOW"));
        String draft = mockMvc.perform(as(get("/api/v1/bulk-inquiries/" + id), customer.token()))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(draft, "$.status")).isEqualTo("DRAFT");
        mockMvc.perform(as(put("/api/v1/bulk-inquiries/" + id), customer.token()).content("""
                {"organizationName":"Example School Events Team","contactEmail":"events@example.com",
                 "contactPhone":"0771234567","categoryId":%d,"requestedProducts":"Graduation Hello Kitty",
                 "quantity":30,"preferredDate":"%s","deliveryArea":"Colombo"}
                """.formatted(category, date))).andExpect(status().isOk());
        mockMvc.perform(as(post("/api/v1/bulk-inquiries/" + id + "/submit"), customer.token()))
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.reference").value(org.hamcrest.Matchers.startsWith("AP-B-")));
        mockMvc.perform(as(put("/api/v1/bulk-inquiries/" + id), customer.token()).content("{\"quantity\":40}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BULK_INQUIRY_SUBMITTED"));
        mockMvc.perform(as(get("/api/v1/admin/bulk-inquiries/" + id), owner.token()))
                .andExpect(jsonPath("$.quantity").value(30));
        mockMvc.perform(as(get("/api/v1/bulk-inquiries/" + id), stranger.token())).andExpect(status().isNotFound());
    }
}
