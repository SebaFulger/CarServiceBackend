package com.carservice.admin;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.security.SecurityErrors;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * The platform area has a chain of its own, which knows only the tokens of platform admins (ADR 0009). They travel in a
 * header that no browser sends by itself, so there is nothing for another site to trigger.
 */
@Configuration(proxyBeanMethods = false)
class AdminSecurityConfig {

    private static final RequestMatcher SIGN_IN =
            PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/api/v1/admin/sessions");

    /** After the one of the management port, where the API does not answer at all. */
    @Bean
    @Order(2)
    SecurityFilterChain platformArea(
            HttpSecurity http,
            AdminAccounts accounts,
            AdminProperties settings,
            SecurityErrors securityErrors,
            ApiErrorWriter errors,
            Clock clock) {
        return http.securityMatcher("/api/v1/admin/**")
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .csrf(AbstractHttpConfigurer::disable)
                .oauth2ResourceServer(bearer -> bearer.bearerTokenResolver(ignoringTheSignIn())
                        .authenticationEntryPoint(securityErrors)
                        .authenticationManagerResolver(request -> accounts::authenticate))
                .addFilterAfter(new AdminRequestLimit(settings, errors, clock), BearerTokenAuthenticationFilter.class)
                .exceptionHandling(refused ->
                        refused.authenticationEntryPoint(securityErrors).accessDeniedHandler(securityErrors))
                .authorizeHttpRequests(requests -> requests.dispatcherTypeMatchers(DispatcherType.ERROR)
                        .permitAll()
                        .requestMatchers(SIGN_IN)
                        .permitAll()
                        .anyRequest()
                        .hasRole(AdminAccounts.ROLE))
                .build();
    }

    /** An old token must not keep anyone from getting a new one. */
    private static BearerTokenResolver ignoringTheSignIn() {
        var header = new DefaultBearerTokenResolver();
        return request -> SIGN_IN.matches(request) ? null : header.resolve(request);
    }
}
