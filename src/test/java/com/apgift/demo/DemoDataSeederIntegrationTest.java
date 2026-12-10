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
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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

    @Test
    void seedsProductsWithImagesAndStockOnceThenRemovesThem() throws Exception {
        String suffix = Long.toString(System.nanoTime() % 10_000_000);
        users.saveAndFlush(new User("Demo Owner", "owner" + suffix + "@demo.apgift.local",
                "+9471" + "%07d".formatted(Long.parseLong(suffix)), "not-used", UserRole.OWNER));

        Result first = seeder.run(Mode.SEED);
        assertThat(first.productsAdded()).isEqualTo(DemoCatalog.ITEMS.size());
        assertThat(first.areasChanged()).isEqualTo(4);
        assertThat(first.datesChanged()).isEqualTo(2);

        String teddy = mockMvc.perform(get("/api/v1/products/classic-teddy-bear")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> urls = JsonPath.read(teddy, "$.images[*].url");
        assertThat(urls).hasSize(2);
        assertThat((String) JsonPath.read(teddy, "$.availability")).isEqualTo("IN_STOCK");
        assertThat(String.valueOf((Object) JsonPath.read(teddy, "$.priceFrom"))).startsWith("1950");
        mockMvc.perform(get(urls.get(0))).andExpect(status().isOk()).andExpect(content().contentType("image/webp"));

        String heart = mockMvc.perform(get("/api/v1/products/valentine-heart-teddy")).andReturn().getResponse()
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
        assertThat(again).isEqualTo(new Result(0, DemoCatalog.ITEMS.size(), 0, 0, 0));

        Result removed = seeder.run(Mode.REMOVE);
        assertThat(removed).isEqualTo(new Result(0, 0, DemoCatalog.ITEMS.size(), 4, 2));
        mockMvc.perform(get("/api/v1/products/classic-teddy-bear")).andExpect(status().isNotFound());
    }

    @Test
    void settingIsOffUnlessExplicitlyEnabled() {
        assertThat(Mode.parse(null)).isEqualTo(Mode.OFF);
        assertThat(Mode.parse("")).isEqualTo(Mode.OFF);
        assertThat(Mode.parse("false")).isEqualTo(Mode.OFF);
        assertThat(Mode.parse("maybe")).isEqualTo(Mode.OFF);
        assertThat(Mode.parse(" TRUE ")).isEqualTo(Mode.SEED);
        assertThat(Mode.parse("remove")).isEqualTo(Mode.REMOVE);
        assertThat(seeder.run(Mode.OFF)).isEqualTo(new Result(0, 0, 0, 0, 0));
    }
}
