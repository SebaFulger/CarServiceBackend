package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

class RateLimitFilterTest {

    private static final String REGISTER = "/api/v1/auth/register";
    private static final String CONFIRM = "/api/v1/auth/register/confirm";
    private static final String RESET = "/api/v1/auth/password-reset";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String MOBILE_LOGIN = "/api/v1/auth/mobile/login";
    private static final String REFRESH = "/api/v1/auth/refresh";
    private static final String VEHICLES = "/api/v1/vehicles";

    private final MovableClock clock = new MovableClock();
    private final RateLimitFilter filter =
            new RateLimitFilter(new RateLimitProperties(2, 3, 4, 6, 3, 5), errorWriter(), clock);

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void refusesTheRequestAfterTheLastAllowedOneAndSaysHowLongToWait() throws Exception {
        assertAllowed(2, REGISTER, "10.0.0.1");

        MockHttpServletResponse refused = send(REGISTER, "10.0.0.1");

        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getHeader("Retry-After")).isEqualTo("1800");
        assertThat(refused.getContentAsString()).contains("\"code\":\"RATE_LIMITED\"");
    }

    @Test
    void allowsRequestsAgainOnceTheWaitIsOver() throws Exception {
        assertAllowed(2, REGISTER, "10.0.0.1");
        clock.advance(Duration.ofMinutes(30));

        assertAllowed(1, REGISTER, "10.0.0.1");
        assertRefused(REGISTER, "10.0.0.1");
    }

    @Test
    void countsEachAddressOnItsOwn() throws Exception {
        assertAllowed(3, LOGIN, "10.0.0.1");
        assertRefused(LOGIN, "10.0.0.1");

        assertAllowed(3, LOGIN, "10.0.0.2");
    }

    @Test
    void countsSignInsOnTheWebAndOnThePhoneTogether() throws Exception {
        assertAllowed(2, LOGIN, "10.0.0.1");
        assertAllowed(1, MOBILE_LOGIN, "10.0.0.1");

        assertRefused(MOBILE_LOGIN, "10.0.0.1");
        assertAllowed(4, REFRESH, "10.0.0.1");
    }

    @Test
    void countsRegistrationsAndPasswordResetsTogether() throws Exception {
        assertAllowed(1, REGISTER, "10.0.0.1");
        assertAllowed(1, RESET, "10.0.0.1");

        assertRefused(REGISTER, "10.0.0.1");
        assertRefused(RESET, "10.0.0.1");
    }

    @Test
    void countsEverythingBehindALinkTogether() throws Exception {
        assertAllowed(2, CONFIRM, "10.0.0.1");
        assertAllowed(1, "/api/v1/auth/register/lookup", "10.0.0.1");
        assertAllowed(2, "/api/v1/auth/invitations/lookup", "10.0.0.1");
        assertAllowed(1, "/api/v1/auth/email-change/lookup", "10.0.0.1");

        assertRefused("/api/v1/auth/invitations/accept", "10.0.0.1");
        assertRefused("/api/v1/auth/email-change/confirm", "10.0.0.1");
        assertRefused("/api/v1/share/report", "10.0.0.1");
        assertRefused("/api/v1/messages/link/lookup", "10.0.0.1");
        assertRefused("/api/v1/messages/link/stop", "10.0.0.1");
        assertAllowed(2, REGISTER, "10.0.0.1");
    }

    @Test
    void countsSignedInUsersByAccountAndNotByAddress() throws Exception {
        signIn();
        assertAllowed(5, VEHICLES, "10.0.0.1");
        assertRefused(VEHICLES, "10.0.0.2");

        signIn();
        assertAllowed(5, VEHICLES, "10.0.0.1");
    }

    @Test
    void countsDocumentsOfAUserTogetherAndApartFromTheRest() throws Exception {
        String car = "/api/v1/vehicles/" + UUID.randomUUID();
        signIn();
        assertAllowed(1, car + "/report.pdf", "10.0.0.1");
        assertAllowed(1, "/api/v1/exports/customers.csv", "10.0.0.1");
        assertAllowed(1, "/api/v1/service-records/" + UUID.randomUUID() + "/report.pdf", "10.0.0.1");
        assertRefused(car + "/report.pdf", "10.0.0.2");
        assertRefused("/api/v1/customers/" + UUID.randomUUID() + "/export", "10.0.0.2");

        assertAllowed(5, car, "10.0.0.1");
    }

    /** Whoever tries out tokens has no account, so the address is all there is to count. */
    @Test
    void countsSharedDocumentsByAddress() throws Exception {
        assertAllowed(3, "/api/v1/share/report.pdf", "10.0.0.1");
        assertRefused("/api/v1/share/report.pdf", "10.0.0.1");
        assertAllowed(3, "/api/v1/share/report.pdf", "10.0.0.2");
    }

    @Test
    void ignoresTheForwardedAddress() throws Exception {
        assertAllowed(2, REGISTER, "10.0.0.1");
        var request = new MockHttpServletRequest("POST", REGISTER);
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Forwarded-For", "10.0.0.9");
        var response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        assertThat(response.getStatus()).isEqualTo(429);
    }

    private void assertAllowed(int times, String path, String address) throws Exception {
        for (int i = 0; i < times; i++) {
            assertThat(send(path, address).getStatus()).isEqualTo(200);
        }
    }

    private void assertRefused(String path, String address) throws Exception {
        assertThat(send(path, address).getStatus()).isEqualTo(429);
    }

    private MockHttpServletResponse send(String path, String address) throws Exception {
        var request = new MockHttpServletRequest(
                path.contains("/auth/") || path.matches(".*/(share|link)/.*") ? "POST" : "GET", path);
        request.setRemoteAddr(address);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {});
        return response;
    }

    private static void signIn() {
        var user = new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
        SecurityContextHolder.getContext()
                .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }

    private static ApiErrorWriter errorWriter() {
        return new ApiErrorWriter(new JsonMapper());
    }

    private static final class MovableClock extends Clock {

        private Instant now = Instant.parse("2026-12-22T10:00:00Z");

        void advance(Duration time) {
            now = now.plus(time);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }
}
