package com.apgift.common;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.common.exception.BusinessRuleException;
import com.apgift.accounts.security.JwtConfig;
import com.apgift.accounts.security.SecurityProperties;
import com.apgift.common.exception.GlobalExceptionHandler;
import com.apgift.common.web.JsonSecurityErrorHandler;
import com.apgift.config.AppProperties;
import com.apgift.config.JacksonConfig;
import com.apgift.config.SecurityConfig;
import com.apgift.config.TimeConfig;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Checks the shared error format and JSON money convention with a test-only controller. */
@WebMvcTest(GlobalExceptionHandlerTest.SampleController.class)
@ActiveProfiles("test")
@Import({GlobalExceptionHandlerTest.SampleController.class, SecurityConfig.class, JsonSecurityErrorHandler.class,
        GlobalExceptionHandler.class, JwtConfig.class, TimeConfig.class, JacksonConfig.class})
@EnableConfigurationProperties({AppProperties.class, SecurityProperties.class})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void validationErrorsUseStandardFormat() throws Exception {
        mockMvc.perform(post("/api/v1/test/items").with(user("tester"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
    }

    @Test
    void malformedJsonIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/test/items").with(user("tester"))
                        .contentType(MediaType.APPLICATION_JSON).content("{oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void businessRuleErrorsAre422() throws Exception {
        mockMvc.perform(get("/api/v1/test/rule").with(user("tester")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DATE_BLOCKED"));
    }

    @Test
    void moneyIsSerialisedAsString() throws Exception {
        mockMvc.perform(get("/api/v1/test/price").with(user("tester")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value("1250.00"));
    }

    @Test
    void unexpectedErrorsHideDetails() throws Exception {
        mockMvc.perform(get("/api/v1/test/boom").with(user("tester")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("Something went wrong. Please try again later."));
    }

    record ItemRequest(@NotBlank String name) {
    }

    record PriceResponse(BigDecimal amount) {
    }

    @RestController
    static class SampleController {

        @PostMapping("/api/v1/test/items")
        ItemRequest create(@Valid @RequestBody ItemRequest request) {
            return request;
        }

        @GetMapping("/api/v1/test/rule")
        void rule() {
            throw new BusinessRuleException("DATE_BLOCKED", "This delivery date is not available.");
        }

        @GetMapping("/api/v1/test/price")
        PriceResponse price() {
            return new PriceResponse(new BigDecimal("1250.00"));
        }

        @GetMapping("/api/v1/test/boom")
        void boom() {
            throw new IllegalStateException("secret internal detail");
        }
    }
}
