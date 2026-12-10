package com.apgift.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.demo.DemoDataSeeder.Mode;
import com.apgift.demo.DemoDataSeeder.Result;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.catalog.product.Occasion;
import com.apgift.catalog.product.PricingMode;
import com.apgift.catalog.product.ProductAdminService;
import com.apgift.catalog.product.ProductDtos.AdminProduct;
import com.apgift.catalog.product.ProductDtos.ProductRequest;
import com.apgift.catalog.product.ProductDtos.VariantRequest;
import com.apgift.catalog.product.ProductStatus;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** DEMO_SEED end to end on an isolated local PostgreSQL database (rolled back after the test). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*")
class DemoDataSeederIntegrationTest {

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
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private DemoDataSeeder seeder;
    @Autowired
    private ProductAdminService products;
    @Autowired
    private CategoryRepository categories;

    @Test
    void seedsProductsWithImagesAndStockOnceThenRemovesThem() throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        long ownerId = users.saveAndFlush(new User("Demo Owner", "owner" + suffix + "@demo.apgift.local",
                "+9471" + "%07d".formatted(Long.parseLong(suffix)), "not-used", UserRole.OWNER)).getId();
        // Two products as an older DEMO_SEED left them: one still in the list, one that was dropped from it.
        long bunny = oldDemoProduct("Snuggle Bunny", "bunny", ownerId);
        long dropped = oldDemoProduct("Classic Teddy Bear", "teddy-brown", ownerId);

        Result first = seeder.run(Mode.SEED);
        assertThat(first.productsAdded()).isEqualTo(DemoCatalog.ITEMS.size() - 1);
        assertThat(first.productsUpdated()).isEqualTo(1);
        assertThat(first.productsArchived()).isEqualTo(1);
        assertThat(first.areasChanged()).isEqualTo(4);
        assertThat(first.datesChanged()).isEqualTo(2);
        assertThat(DemoCatalog.ITEMS).hasSize(24);
        assertThat(products.get(dropped).status()).isEqualTo(ProductStatus.ARCHIVED);
        assertThat(products.get(bunny).images()).hasSize(4);

        String teddy = mockMvc.perform(get("/api/v1/products/classic-brown-teddy-bear")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> urls = JsonPath.read(teddy, "$.images[*].url");
        assertThat(urls).hasSize(4);
        assertThat((String) JsonPath.read(teddy, "$.availability")).isEqualTo("IN_STOCK");
        assertThat(String.valueOf((Object) JsonPath.read(teddy, "$.priceFrom"))).startsWith("2450");
        mockMvc.perform(get(urls.get(0))).andExpect(status().isOk()).andExpect(content().contentType("image/webp"));

        String heart = mockMvc.perform(get("/api/v1/products/blush-pink-teddy-bear")).andReturn().getResponse()
                .getContentAsString();
        assertThat((String) JsonPath.read(heart, "$.availability")).isEqualTo("LOW_STOCK");
        String cake = mockMvc.perform(get("/api/v1/products/custom-celebration-cake")).andReturn().getResponse()
                .getContentAsString();
        assertThat((String) JsonPath.read(cake, "$.pricingMode")).isEqualTo("QUOTATION_REQUIRED");
        assertThat((Object) JsonPath.read(cake, "$.priceFrom")).isNull();
        String mug = mockMvc.perform(get("/api/v1/products/personalised-name-mug")).andReturn().getResponse()
                .getContentAsString();
        assertThat((String) JsonPath.read(mug, "$.availability")).isEqualTo("MADE_TO_ORDER");
        assertThat((List<?>) JsonPath.read(mug, "$.customizationFields")).hasSize(2);

        Result again = seeder.run(Mode.SEED);
        assertThat(again).isEqualTo(new Result(0, 0, DemoCatalog.ITEMS.size(), 0, 0, 0));

        Result removed = seeder.run(Mode.REMOVE);
        assertThat(removed).isEqualTo(new Result(0, 0, 0, DemoCatalog.ITEMS.size(), 4, 2));
        mockMvc.perform(get("/api/v1/products/classic-brown-teddy-bear")).andExpect(status().isNotFound());
    }

    private long oldDemoProduct(String name, String oldImageKey, long ownerId) throws Exception {
        Long categoryId = categories.findBySlug("teddy-bears").orElseThrow().getId();
        AdminProduct p = products.create(new ProductRequest(categoryId, name, null, null, PricingMode.FIXED_PRICE,
                FulfilmentType.STOCKED, 0, true, false, Set.of(Occasion.OTHER),
                List.of(new VariantRequest(null, null, null, new BigDecimal("1000.00"), true)), List.of(), null));
        byte[] webp = new ClassPathResource("demo/images/apgift-demo-04-cream-bunny-1.webp").getContentAsByteArray();
        products.addImage(p.id(), new MockMultipartFile("file", "apgift-demo-" + oldImageKey + ".webp", "image/webp",
                webp), null, null, ownerId);
        products.changeStatus(p.id(), ProductStatus.ACTIVE);
        return p.id();
    }

    @Test
    void settingIsOffUnlessExplicitlyEnabled() {
        assertThat(Mode.parse(null)).isEqualTo(Mode.OFF);
        assertThat(Mode.parse("")).isEqualTo(Mode.OFF);
        assertThat(Mode.parse("false")).isEqualTo(Mode.OFF);
        assertThat(Mode.parse("maybe")).isEqualTo(Mode.OFF);
        assertThat(Mode.parse(" TRUE ")).isEqualTo(Mode.SEED);
        assertThat(Mode.parse("remove")).isEqualTo(Mode.REMOVE);
        assertThat(seeder.run(Mode.OFF)).isEqualTo(new Result(0, 0, 0, 0, 0, 0));
    }
}
