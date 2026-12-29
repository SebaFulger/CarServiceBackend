package com.carservice.auth;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.security.SecurityErrors;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.StrictHttpFirewall;
import org.springframework.web.context.support.WebApplicationContextUtils;

/** Who gets past the filters. What each role may do is declared on the controller methods. */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity(prePostEnabled = false, jsr250Enabled = true)
class SecurityConfig {

    /** For the container's health check and for Prometheus, which cannot sign in. The API does not answer there. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain managementPort(HttpSecurity http, SecurityErrors securityErrors) {
        return http.securityMatcher(SecurityConfig::arrivedAtTheManagementPort)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .csrf(AbstractHttpConfigurer::disable)
                .exceptionHandling(refused ->
                        refused.authenticationEntryPoint(securityErrors).accessDeniedHandler(securityErrors))
                .authorizeHttpRequests(requests -> requests.requestMatchers(
                                "/actuator/health/liveness", "/actuator/health/readiness", "/actuator/prometheus")
                        .permitAll()
                        .anyRequest()
                        .denyAll())
                .build();
    }

    @Bean
    SecurityFilterChain api(
            HttpSecurity http,
            AccessTokens accessTokens,
            AccountCheck accountCheck,
            SessionProperties sessions,
            RateLimitProperties limits,
            SecurityErrors securityErrors,
            ApiErrorWriter errors,
            Clock clock) {
        return http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .csrf(csrf -> csrf.requireCsrfProtectionMatcher(PublicEndpoint::needsCsrfToken)
                        .csrfTokenRepository(csrfCookie(sessions.secureCookies()))
                        .csrfTokenRequestHandler(new HeaderOnlyCsrfToken())
                        // The default deletes the cookie at every authentication, and each bearer token is one.
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                .oauth2ResourceServer(bearer -> bearer.bearerTokenResolver(ignoringPublicEndpoints())
                        .authenticationEntryPoint(securityErrors)
                        .jwt(jwt -> jwt.decoder(accessTokens).jwtAuthenticationConverter(accountCheck::authenticate)))
                .addFilterAfter(new RateLimitFilter(limits, errors, clock), BearerTokenAuthenticationFilter.class)
                .exceptionHandling(refused ->
                        refused.authenticationEntryPoint(securityErrors).accessDeniedHandler(securityErrors))
                .authorizeHttpRequests(requests -> requests
                        // Without this, the container's error page would turn every other error into a 401.
                        .dispatcherTypeMatchers(DispatcherType.ERROR)
                        .permitAll()
                        .requestMatchers(PublicEndpoint::matches)
                        .permitAll()
                        // For platform admins, who get their own sign-in in Phase 3.
                        .requestMatchers("/api/v1/admin/**")
                        .denyAll()
                        .requestMatchers("/api/v1/**")
                        .authenticated()
                        .anyRequest()
                        .denyAll())
                .build();
    }

    /** PostgreSQL cannot store the NUL character. The rest of the strict defaults stay as they are. */
    @Bean
    HttpFirewall requestFirewall() {
        var firewall = new StrictHttpFirewall();
        firewall.setAllowedParameterValues(value -> value.indexOf('\0') < 0);
        return firewall;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** Asks the server that took the request. The port in the Host header is whatever the client wrote. */
    private static boolean arrivedAtTheManagementPort(HttpServletRequest request) {
        return WebServerApplicationContext.hasServerNamespace(
                WebApplicationContextUtils.getWebApplicationContext(request.getServletContext()), "management");
    }

    /**
     * On a public endpoint an expired token would block the sign-in that replaces it, and a valid one would make
     * Spring Security skip the CSRF check.
     */
    private static BearerTokenResolver ignoringPublicEndpoints() {
        var header = new DefaultBearerTokenResolver();
        return request -> PublicEndpoint.matches(request) ? null : header.resolve(request);
    }

    private static CookieCsrfTokenRepository csrfCookie(boolean secure) {
        var repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookiePath("/");
        repository.setCookieCustomizer(cookie -> cookie.secure(secure).sameSite("Strict"));
        return repository;
    }

    /** Spring would also take the token from a request parameter, which the contract does not offer. */
    private static final class HeaderOnlyCsrfToken extends CsrfTokenRequestAttributeHandler {

        @Override
        public @Nullable String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken expected) {
            return request.getHeader(expected.getHeaderName());
        }
    }
}
