package com.apgift.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI metadata. Swagger UI is only exposed when springdoc is enabled (dev profile). */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI apGiftOpenApi() {
        return new OpenAPI().info(new Info()
                .title("AP Gift and Teddy Bears API")
                .version("v1")
                .description("REST API for the AP Gift customer website and owner dashboard."));
    }
}
