package com.apgift.config;

import com.apgift.common.web.ApiPaths;
import com.apgift.common.web.JsonSecurityErrorHandler;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Stateless JSON API secured with JWT bearer tokens (Issue #2). Public: health check,
 * register, login, refresh, logout, password recovery, auth capabilities, public business
 * information, file downloads (which check file visibility themselves) and the public catalog
 * (products and categories, Module 2), carts and inquiry drafts for guests (Module 3), plus API docs in
 * the dev profile. {@code /api/v1/admin/**} is
 * OWNER only; everything else needs a valid token. Do not open more endpoints here
 * without a matching authorization rule. Method security ({@code @PreAuthorize}) is on.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JsonSecurityErrorHandler securityErrorHandler,
            JwtAuthenticationConverter jwtAuthenticationConverter,
            @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled) throws Exception {

        http
                // Bearer-token API: CSRF tokens are not needed because browsers never attach the token
                // automatically. The only cookie (refresh token) is limited to /api/v1/auth, SameSite,
                // HttpOnly, and its endpoints require the X-Requested-With header (see RefreshCookies).
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> { })
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(securityErrorHandler)
                        .accessDeniedHandler(securityErrorHandler))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(securityErrorHandler)
                        .accessDeniedHandler(securityErrorHandler))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.GET, ApiPaths.V1 + "/health").permitAll();
                    auth.requestMatchers(HttpMethod.POST, ApiPaths.V1 + "/auth/register", ApiPaths.V1 + "/auth/login",
                            ApiPaths.V1 + "/auth/refresh", ApiPaths.V1 + "/auth/logout",
                            ApiPaths.V1 + "/auth/password/forgot", ApiPaths.V1 + "/auth/password/reset").permitAll();
                    auth.requestMatchers(HttpMethod.GET, ApiPaths.V1 + "/auth/capabilities", ApiPaths.V1 + "/business",
                            ApiPaths.V1 + "/files/*").permitAll();
                    // Module 2: public catalog browsing for guests
                    auth.requestMatchers(HttpMethod.GET, ApiPaths.V1 + "/products", ApiPaths.V1 + "/products/*",
                            ApiPaths.V1 + "/categories").permitAll();
                    // Module 3: guests may build carts, gift boxes, special requests and bulk inquiry drafts.
                    // The services decide per action (guest cookie or customer token; owners are refused;
                    // checkout drafts and inquiry submission need a customer login).
                    auth.requestMatchers(ApiPaths.V1 + "/cart", ApiPaths.V1 + "/cart/**",
                            ApiPaths.V1 + "/bulk-inquiries", ApiPaths.V1 + "/bulk-inquiries/**").permitAll();
                    // Module 8: public delivery calendar and approved delivery areas (read-only)
                    auth.requestMatchers(HttpMethod.GET, ApiPaths.V1 + "/delivery/availability",
                            ApiPaths.V1 + "/delivery/areas").permitAll();
                    // Module 8: public order tracking (phone verification; data only with a tracking token or as the
                    // signed-in owner of the order, checked in TrackingService)
                    auth.requestMatchers(HttpMethod.POST, ApiPaths.V1 + "/tracking/verify",
                            ApiPaths.V1 + "/tracking/verify/confirm").permitAll();
                    auth.requestMatchers(HttpMethod.GET, ApiPaths.V1 + "/tracking/*").permitAll();
                    // Module 7: enabled checkout payment methods (no bank account details)
                    auth.requestMatchers(HttpMethod.GET, ApiPaths.V1 + "/payment-methods").permitAll();
                    auth.requestMatchers(HttpMethod.POST, ApiPaths.V1 + "/webhooks/stripe").permitAll();
                    auth.requestMatchers("/error").permitAll();
                    if (apiDocsEnabled) {
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    auth.requestMatchers(ApiPaths.ADMIN + "/**").hasRole("OWNER");
                    auth.anyRequest().authenticated();
                });

        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(AppProperties properties) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(properties.cors().allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Idempotency-Key",
                "X-Requested-With", "X-Tracking-Token"));
        config.setExposedHeaders(List.of("Location", "Retry-After", "Content-Disposition"));
        config.setAllowCredentials(true); // refresh cookie; origins are an explicit list, never "*"
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration(ApiPaths.V1 + "/**", config);
        return source;
    }
}
