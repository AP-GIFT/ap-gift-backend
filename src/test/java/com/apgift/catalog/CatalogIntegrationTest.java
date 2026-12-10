package com.apgift.catalog;

import static com.apgift.catalog.CatalogTestSupport.bearer;
import static com.apgift.catalog.CatalogTestSupport.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.common.exception.BusinessRuleException;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** Module 2 end-to-end tests on an isolated local PostgreSQL database (each test is rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = CatalogTestSupport.LOCAL_ONLY)
class CatalogIntegrationTest {

    private static final String TEDDY_VARIANTS = """
            [{"size":"2.5 Feet","color":"Cream","price":"2900.00"},
             {"size":"3.5 Feet","color":"Cream","price":"4400.00"},
             {"size":"3.5 Feet","color":"Pink","price":"4400"}]""";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        CatalogTestSupport.register(registry);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private CatalogLookupService lookup;

    private String owner;
    private long teddyCategory;
    private long cakeCategory;

    @BeforeEach
    void setUp() throws Exception {
        owner = CatalogTestSupport.token(mockMvc, users, encoder, UserRole.OWNER);
        teddyCategory = categories.findBySlug("teddy-bears").orElseThrow().getId();
        cakeCategory = categories.findBySlug("customized-cakes").orElseThrow().getId();
    }

    private ResultActions createProduct(String json) throws Exception {
        return mockMvc.perform(bearer(post("/api/v1/admin/products"), owner).contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private long created(ResultActions result) throws Exception {
        Number id = JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.id");
        return id.longValue();
    }

    private ResultActions setStatus(long id, String value) throws Exception {
        return mockMvc.perform(bearer(patch("/api/v1/admin/products/" + id + "/status"), owner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + value + "\"}"));
    }

    private long activeTeddy(String name) throws Exception {
        long id = created(createProduct(product(teddyCategory, name, "FIXED_PRICE", "STOCKED", true, TEDDY_VARIANTS)));
        setStatus(id, "ACTIVE").andExpect(status().isOk());
        return id;
    }

    @Test
    void guestsSeeSeededCategoriesButNotInactiveProducts() throws Exception {
        long id = created(createProduct(product(teddyCategory, "Winter Bear", "FIXED_PRICE", "STOCKED", false,
                TEDDY_VARIANTS)));
        mockMvc.perform(get("/api/v1/categories")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].slug", hasItem("teddy-bears")))
                .andExpect(jsonPath("$[*].slug", hasItem("customized-cakes")));
        mockMvc.perform(get("/api/v1/products/" + id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/products").param("q", "Winter Bear"))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void activeProductIsPublicWithVariantPricesAndNoStockQuantities() throws Exception {
        long id = activeTeddy("3.5 Feet Teddy Bear");
        mockMvc.perform(get("/api/v1/products/3-5-feet-teddy-bear")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.priceFrom").value("2900.00"))
                .andExpect(jsonPath("$.priceTo").value("4400.00"))
                .andExpect(jsonPath("$.variants", hasSize(3)))
                .andExpect(jsonPath("$.variants[1].price").value("4400.00"))
                .andExpect(jsonPath("$.sizes", hasSize(2)))
                .andExpect(jsonPath("$.colors", hasSize(2)))
                // Module 6 is connected: a stocked product that never received stock is out of stock.
                .andExpect(jsonPath("$.availability").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.variants[0].stock").doesNotExist())
                .andExpect(jsonPath("$.variants[0].quantity").doesNotExist())
                .andExpect(jsonPath("$.status").doesNotExist())
                .andExpect(jsonPath("$.giftBoxEligible").value(true));
    }

    @Test
    void quotationProductsNeverCarryFixedPrices() throws Exception {
        createProduct(product(cakeCategory, "Customized Cake", "QUOTATION_REQUIRED", "MADE_TO_ORDER", false,
                "[{\"size\":\"1 kg\",\"price\":\"5000\"}]"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PRICE_NOT_ALLOWED"));
        createProduct(product(cakeCategory, "Customized Cake", "QUOTATION_REQUIRED", "MADE_TO_ORDER", true,
                "[{\"size\":\"1 kg\"}]"))
                .andExpect(jsonPath("$.code").value("GIFT_BOX_REQUIRES_FIXED_PRICE"));
        long id = created(createProduct(product(cakeCategory, "Customized Cake", "QUOTATION_REQUIRED",
                "MADE_TO_ORDER", false, "[{\"size\":\"1 kg\"},{\"size\":\"2 kg\"}]")));
        setStatus(id, "ACTIVE").andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/products/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pricingMode").value("QUOTATION_REQUIRED"))
                .andExpect(jsonPath("$.priceFrom").value(nullValue()))
                .andExpect(jsonPath("$.variants[0].price").value(nullValue()))
                .andExpect(jsonPath("$.availability").value("MADE_TO_ORDER"));
    }

    @Test
    void fixedPriceProductsNeedPricesAndUniqueOptions() throws Exception {
        createProduct(product(teddyCategory, "Little Bunny", "FIXED_PRICE", "STOCKED", false, "[{\"size\":\"Small\"}]"))
                .andExpect(jsonPath("$.code").value("PRICE_REQUIRED"));
        createProduct(product(teddyCategory, "Little Bunny", "FIXED_PRICE", "STOCKED", false,
                "[{\"size\":\"Small\",\"price\":\"950\"},{\"size\":\"small\",\"price\":\"990\"}]"))
                .andExpect(jsonPath("$.code").value("DUPLICATE_VARIANT"));
        createProduct(product(teddyCategory, "Little Bunny", "FIXED_PRICE", "STOCKED", false,
                "[{\"size\":\"Small\",\"price\":\"-5\"}]"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        createProduct(product(teddyCategory, "", "FIXED_PRICE", "STOCKED", false, "[]"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyTheOwnerCanAdministerTheCatalog() throws Exception {
        String customer = CatalogTestSupport.token(mockMvc, users, encoder, UserRole.CUSTOMER);
        mockMvc.perform(bearer(get("/api/v1/admin/products"), customer)).andExpect(status().isForbidden());
        mockMvc.perform(bearer(post("/api/v1/admin/categories"), customer).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hacked\",\"displayOrder\":1}")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/dashboard")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/products")).andExpect(status().isUnauthorized());
    }

    @Test
    void searchFiltersSortsAndPaginates() throws Exception {
        activeTeddy("Classic Cuddle Teddy");
        long mug = created(createProduct(product(categories.findBySlug("customized-mugs").orElseThrow().getId(),
                "Printed Mug", "FIXED_PRICE", "MADE_TO_ORDER", false, "[{\"price\":\"1500\"}]")));
        setStatus(mug, "ACTIVE").andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/products").param("q", "cuddle"))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/v1/products").param("category", "customized-mugs"))
                .andExpect(jsonPath("$.content[0].name").value("Printed Mug"));
        mockMvc.perform(get("/api/v1/products").param("q", "u").param("maxPrice", "2000"))
                .andExpect(jsonPath("$.content[*].name", hasItem("Printed Mug")))
                .andExpect(jsonPath("$.content[*].name", not(hasItem("Classic Cuddle Teddy"))));
        mockMvc.perform(get("/api/v1/products").param("colors", "pink"))
                .andExpect(jsonPath("$.content[*].name", hasItem("Classic Cuddle Teddy")))
                .andExpect(jsonPath("$.content[*].name", not(hasItem("Printed Mug"))));
        mockMvc.perform(get("/api/v1/products").param("sizes", "2.5 Feet").param("occasion", "BIRTHDAY"))
                .andExpect(jsonPath("$.content[*].name", hasItem("Classic Cuddle Teddy")));
        mockMvc.perform(get("/api/v1/products").param("q", "u").param("sort", "price_asc").param("size", "1"))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].name").value("Printed Mug"))
                .andExpect(jsonPath("$.totalPages").value(2));
        mockMvc.perform(get("/api/v1/products/facets").param("category", "teddy-bears"))
                .andExpect(jsonPath("$.sizes", hasItem("3.5 Feet")))
                .andExpect(jsonPath("$.colors", hasItem("Pink")))
                .andExpect(jsonPath("$.minPrice").value("2900.00"));
        mockMvc.perform(get("/api/v1/products").param("q", "%"))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void updatesUseVersionsAndRemovedOptionsAreDeactivated() throws Exception {
        long id = activeTeddy("Winter Bear");
        String admin = mockMvc.perform(bearer(get("/api/v1/admin/products/" + id), owner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Number version = JsonPath.read(admin, "$.version");
        Number keepId = JsonPath.read(admin, "$.variants[0].id");
        String update = product(teddyCategory, "Winter Bear", "FIXED_PRICE", "STOCKED", true,
                "[{\"id\":%d,\"size\":\"2.5 Feet\",\"color\":\"Cream\",\"price\":\"3100\"}]".formatted(keepId.longValue()))
                .replace("\"customizationFields\":[]",
                        "\"customizationFields\":[{\"key\":\"card_message\",\"label\":\"Card message\",\"type\":\"TEXT\",\"required\":true,\"maxLength\":120}],\"version\":"
                                + version);
        mockMvc.perform(bearer(patch("/api/v1/admin/products/" + id), owner).contentType(MediaType.APPLICATION_JSON)
                .content(update.replace("\"version\":" + version, "\"version\":" + (version.longValue() + 5))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_DATA"));
        mockMvc.perform(bearer(patch("/api/v1/admin/products/" + id), owner).contentType(MediaType.APPLICATION_JSON)
                .content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variants", hasSize(3)))
                .andExpect(jsonPath("$.variants[?(@.active == false)]", hasSize(2)))
                .andExpect(jsonPath("$.priceFrom").value("3100.00"));
        mockMvc.perform(get("/api/v1/products/" + id))
                .andExpect(jsonPath("$.variants", hasSize(1)))
                .andExpect(jsonPath("$.customizationFields[0].key").value("card_message"));
        mockMvc.perform(get("/api/v1/products").param("q", "Winter"))
                .andExpect(jsonPath("$.content[0].personalisable").value(true));
    }

    @Test
    void archivedProductsAreHiddenAndCannotBeActivatedDirectly() throws Exception {
        long id = activeTeddy("Graduation Bear");
        setStatus(id, "ARCHIVED").andExpect(status().isOk()).andExpect(jsonPath("$.archivedAt").isNotEmpty());
        mockMvc.perform(get("/api/v1/products/" + id)).andExpect(status().isNotFound());
        setStatus(id, "ACTIVE").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PRODUCT_ARCHIVED"));
        mockMvc.perform(bearer(get("/api/v1/admin/products"), owner))
                .andExpect(jsonPath("$.content[*].id", not(hasItem((int) id))));
        mockMvc.perform(bearer(get("/api/v1/admin/products").param("status", "ARCHIVED"), owner))
                .andExpect(jsonPath("$.content[*].id", hasItem((int) id)));
        setStatus(id, "INACTIVE").andExpect(status().isOk());
        setStatus(id, "ACTIVE").andExpect(status().isOk());
    }

    @Test
    void ownerManagesProductImagesThroughSecureUploads() throws Exception {
        long id = activeTeddy("Photo Bear");
        String body = mockMvc.perform(multipart("/api/v1/admin/products/" + id + "/images")
                        .file(new MockMultipartFile("file", "bear.png", "image/png", CatalogTestSupport.PNG)).header("Authorization", "Bearer " + owner)
                        .param("altText", "Cream bear"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.images", hasSize(1)))
                .andExpect(jsonPath("$.images[0].url", startsWith("/api/v1/files/")))
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(multipart("/api/v1/admin/products/" + id + "/images")
                        .file(new MockMultipartFile("file", "x.png", "image/png", "not an image".getBytes())).header("Authorization", "Bearer " + owner))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED"));
        String second = mockMvc.perform(multipart("/api/v1/admin/products/" + id + "/images")
                        .file(new MockMultipartFile("file", "b.png", "image/png", CatalogTestSupport.PNG)).header("Authorization", "Bearer " + owner))
                .andReturn().getResponse().getContentAsString();
        Number first = JsonPath.read(body, "$.images[0].id");
        Number other = JsonPath.read(second, "$.images[1].id");
        String url = JsonPath.read(second, "$.images[1].url");
        mockMvc.perform(bearer(put("/api/v1/admin/products/" + id + "/images/order"), owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"imageIds\":[%d,%d]}".formatted(other, first)))
                .andExpect(jsonPath("$.images[0].id").value(other));
        mockMvc.perform(get(url)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/products").param("q", "Photo Bear"))
                .andExpect(jsonPath("$.content[0].image.url").value(url));
        mockMvc.perform(bearer(delete("/api/v1/admin/products/" + id + "/images/" + first), owner))
                .andExpect(jsonPath("$.images", hasSize(1)));
    }

    @Test
    void categoriesCanBeCreatedRenamedAndDeactivated() throws Exception {
        String created = mockMvc.perform(bearer(post("/api/v1/admin/categories"), owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Valentine Specials\",\"description\":\"Seasonal\",\"displayOrder\":11}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("valentine-specials"))
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(bearer(post("/api/v1/admin/categories"), owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"teddy bears\",\"displayOrder\":1}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
        Number catId = JsonPath.read(created, "$.id");
        long id = created(createProduct(product(catId.longValue(), "Rose Box", "FIXED_PRICE", "STOCKED", true,
                "[{\"price\":\"2200\"}]")));
        setStatus(id, "ACTIVE").andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/products/" + id)).andExpect(status().isOk());
        mockMvc.perform(bearer(patch("/api/v1/admin/categories/" + catId), owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Valentine Gifts\",\"displayOrder\":11,\"active\":false,\"version\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.activeProductCount").value(1));
        mockMvc.perform(get("/api/v1/products/" + id)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(jsonPath("$[*].slug", not(hasItem("valentine-specials"))));
    }

    @Test
    void dashboardReportsCatalogFiguresAndUnavailableSources() throws Exception {
        activeTeddy("Dashboard Bear");
        mockMvc.perform(bearer(get("/api/v1/admin/dashboard").param("from", "2026-12-01").param("to", "2026-12-06"),
                        owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-12-01"))
                .andExpect(jsonPath("$.catalog.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.catalog.data.activeProducts").isNumber())
                .andExpect(jsonPath("$.catalog.data.stockDataAvailable").value(true))
                .andExpect(jsonPath("$.catalog.data.outOfStockProducts").isNumber())
                // Module 4 now feeds real order figures (no invented data)
                .andExpect(jsonPath("$.orders.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.orders.sourceModule").value("M4_ORDERS"))
                .andExpect(jsonPath("$.orders.data.totalOrders").isNumber())
                // Module 7 Part B now feeds real sales and payment figures
                .andExpect(jsonPath("$.finance.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.finance.data.salesRevenue").isString())
                .andExpect(jsonPath("$.finance.data.paymentsAwaitingVerification").isNumber())
                .andExpect(jsonPath("$.deliveries.status").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.inventory.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.quotations.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.quotations.data.customRequestsAwaitingReview").isNumber())
                .andExpect(jsonPath("$.quotations.data.overdueOutsourcedJobs").isNumber())
                .andExpect(jsonPath("$.designApprovals.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.designApprovals.data.pendingDesignApprovals").isNumber());
        mockMvc.perform(bearer(get("/api/v1/admin/dashboard").param("from", "2026-12-06").param("to", "2026-12-01"),
                owner)).andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        mockMvc.perform(bearer(get("/api/v1/admin/products/summary"), owner))
                .andExpect(jsonPath("$.activeProducts").isNumber());
    }

    @Test
    void lookupServiceGivesOtherModulesCurrentPricesAndSellability() throws Exception {
        long id = activeTeddy("Lookup Bear");
        var product = lookup.findProduct(id).orElseThrow();
        var variant = product.variants().getFirst();
        assertThat(variant.unitPrice()).isEqualByComparingTo(new BigDecimal("2900.00"));
        assertThat(variant.sellable()).isTrue();
        assertThat(variant.variantLabel()).isEqualTo("2.5 Feet / Cream");
        assertThat(lookup.requireSellableVariant(variant.variantId()).sku()).startsWith("APG-");
        setStatus(id, "INACTIVE").andExpect(status().isOk());
        assertThatThrownBy(() -> lookup.requireSellableVariant(variant.variantId()))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("no longer available");
    }
}
