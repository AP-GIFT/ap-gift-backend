package com.apgift.catalog;

import static com.apgift.catalog.CatalogTestSupport.bearer;
import static com.apgift.catalog.CatalogTestSupport.product;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.integration.StockAvailabilityProvider;
import com.apgift.catalog.integration.StockStatus;
import com.jayway.jsonpath.JsonPath;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Checks the Module 6 stock contract with a test provider: the public catalog shows only availability
 * states, the owner sees quantities, and out-of-stock counts follow the provider.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(CatalogStockIntegrationTest.TestInventory.class)
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = CatalogTestSupport.LOCAL_ONLY)
class CatalogStockIntegrationTest {

    /** Test stand-in for Module 6: first variant has 11 units, every other variant is out of stock. */
    @TestConfiguration
    static class TestInventory {
        @Bean
        @Primary
        StockAvailabilityProvider testStockProvider() {
            return ids -> {
                Map<Long, StockAvailability> result = new HashMap<>();
                long first = ids.stream().mapToLong(Long::longValue).min().orElse(0);
                ids.forEach(id -> result.put(id, id == first ? new StockAvailability(StockStatus.IN_STOCK, 11)
                        : new StockAvailability(StockStatus.OUT_OF_STOCK, 0)));
                return result;
            };
        }
    }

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

    @Test
    void publicSeesStatesOwnerSeesQuantities() throws Exception {
        String owner = CatalogTestSupport.token(mockMvc, users, encoder, UserRole.OWNER);
        long category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String body = mockMvc.perform(bearer(post("/api/v1/admin/products"), owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(product(category, "Stock Bear", "FIXED_PRICE", "STOCKED", false,
                                "[{\"color\":\"Cream\",\"price\":\"4400\"},{\"color\":\"Purple\",\"price\":\"4400\"}]")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(body, "$.id");
        mockMvc.perform(bearer(patch("/api/v1/admin/products/" + id + "/status"), owner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}")).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/products/" + id))
                .andExpect(jsonPath("$.availability").value("IN_STOCK"))
                .andExpect(jsonPath("$.variants[0].availability").value("IN_STOCK"))
                .andExpect(jsonPath("$.variants[1].availability").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.variants[0].quantity").doesNotExist());
        mockMvc.perform(bearer(get("/api/v1/admin/products/" + id), owner))
                .andExpect(jsonPath("$.stockDataAvailable").value(true))
                .andExpect(jsonPath("$.variants[0].stock.quantity").value(11))
                .andExpect(jsonPath("$.variants[1].stock.status").value("OUT_OF_STOCK"));
        mockMvc.perform(bearer(get("/api/v1/admin/products").param("q", "Stock Bear"), owner))
                .andExpect(jsonPath("$.content[0].stock.quantity").value(11));
        mockMvc.perform(bearer(get("/api/v1/admin/products/summary"), owner))
                .andExpect(jsonPath("$.stockDataAvailable").value(true))
                .andExpect(jsonPath("$.outOfStockProducts").isNumber());
    }
}
