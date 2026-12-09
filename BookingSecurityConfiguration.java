package com.ticketflow.booking_service.security;

import com.ticketflow.booking_service.exception.ApiProblems;
import com.ticketflow.booking_service.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
public class BookingSecurityConfiguration {
    @Bean
    JwtDecoder bookingJwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
            @Value("${booking.security.audience}") String audience,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri:}") String jwks) {
        if (issuer.isBlank() || audience.isBlank()) {
            throw new IllegalArgumentException("Booking JWT issuer and audience are required");
        }

        return new SupplierJwtDecoder(() -> {
            NimbusJwtDecoder decoder = jwks.isBlank()
                    ? NimbusJwtDecoder.withIssuerLocation(issuer).build()
                    : NimbusJwtDecoder.withJwkSetUri(jwks).build();
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    JwtValidators.createDefaultWithIssuer(issuer),
                    jwt -> jwt.getExpiresAt() != null && jwt.getSubject() != null
                            && !jwt.getSubject().isBlank() && jwt.getAudience() != null
                            && jwt.getAudience().contains(audience)
                            ? OAuth2TokenValidatorResult.success()
                            : OAuth2TokenValidatorResult.failure(
                                    new OAuth2Error("invalid_token", "Required token claims are missing or invalid", null))));
            return decoder;
        });
    }

    @Bean
    SecurityFilterChain bookingSecurity(HttpSecurity http, ObjectMapper json,
                                       @Value("${booking.security.role-claim-path}") String claimPath,
                                       @Value("${booking.creation.enabled:false}") boolean creationEnabled) throws Exception {
        if (claimPath.isBlank()) {
            throw new IllegalArgumentException("Booking JWT role claim path is required");
        }
        JwtAuthenticationConverter roles = new JwtAuthenticationConverter();
        roles.setJwtGrantedAuthoritiesConverter(jwt -> {
            Object value = jwt.getClaims();
            for (String segment : claimPath.split("\\.")) {
                value = value instanceof Map<?, ?> map ? map.get(segment) : null;
            }
            return value instanceof Collection<?> claims && claims.contains("CLIENT")
                    ? List.of(new SimpleGrantedAuthority("ROLE_CLIENT")) : List.of();
        });

        return http.csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/bookings/{eventId}").hasRole("CLIENT");
                    if (creationEnabled) {
                        auth.requestMatchers(HttpMethod.POST, "/api/v1/bookings").hasRole("CLIENT");
                    }
                    auth.anyRequest().denyAll();
                })
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) ->
                                unauthorized(json, request, response, "Bearer"))
                        .accessDeniedHandler((request, response, error) -> writeProblem(
                                json, request, response, HttpStatus.FORBIDDEN, "Access denied.")))
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(roles))
                        .authenticationEntryPoint((request, response, error) ->
                                unauthorized(json, request, response, "Bearer error=\"invalid_token\"")))
                .build();
    }

    private static void unauthorized(ObjectMapper json, HttpServletRequest request, HttpServletResponse response,
                                     String challenge) throws IOException {
        response.setHeader("WWW-Authenticate", challenge);
        writeProblem(json, request, response, HttpStatus.UNAUTHORIZED, "A valid bearer token is required.");
    }

    private static void writeProblem(ObjectMapper json, HttpServletRequest request, HttpServletResponse response,
                                     HttpStatus status, String detail) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(),
                ApiProblems.create(status, detail, request.getAttribute(CorrelationIdFilter.ATTRIBUTE)));
    }

    @Bean
    @Profile("standalone")
    StandaloneEndpoints standaloneEndpoints(
            @Value("${server.address}") String bindAddress,
            @Value("${spring.cloud.openfeign.client.config.event-service.url}") URI event,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") URI jwks) {
        if (!isLoopback(bindAddress) || !isLoopbackHttp(event) || !isLoopbackHttp(jwks)) {
            throw new IllegalArgumentException("Standalone Booking, Event and JWKS must use loopback addresses");
        }
        return new StandaloneEndpoints();
    }

    private static boolean isLoopbackHttp(URI uri) {
        return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && isLoopback(uri.getHost());
    }

    private static boolean isLoopback(String host) {
        return "127.0.0.1".equals(host) || "[::1]".equals(host) || "::1".equals(host);
    }

    record StandaloneEndpoints() {
    }
}
