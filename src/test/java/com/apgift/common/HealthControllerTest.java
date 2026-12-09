package com.apgift.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.security.JwtConfig;
import com.apgift.accounts.security.SecurityProperties;
import com.apgift.common.exception.GlobalExceptionHandler;
import com.apgift.common.health.HealthController;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.web.JsonSecurityErrorHandler;
import com.apgift.config.SecurityConfig;
import com.apgift.config.TimeConfig;
import com.apgift.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;


@WebMvcTest(HealthController.class)
@ActiveProfiles("test")
@Import({SecurityConfig.class, JsonSecurityErrorHandler.class, GlobalExceptionHandler.class, JwtConfig.class,
        TimeConfig.class,
        BusinessTime.class})
@EnableConfigurationProperties({AppProperties.class, SecurityProperties.class})
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthIsPublic() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("ap-gift-backend"));
    }

    @Test
    void otherEndpointsRequireAuthenticationWithStandardErrorBody() throws Exception {
        mockMvc.perform(get("/api/v1/admin/anything"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.path").value("/api/v1/admin/anything"));
    }

    @Test
    void corsAllowsTheFrontendDevOrigin() throws Exception {
        mockMvc.perform(get("/api/v1/health").header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void corsRejectsUnknownOrigins() throws Exception {
        mockMvc.perform(get("/api/v1/health").header("Origin", "http://evil.example"))
                .andExpect(status().isForbidden());
    }
}
