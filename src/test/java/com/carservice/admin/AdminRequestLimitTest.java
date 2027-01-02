package com.carservice.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class AdminRequestLimitTest {

    private final AdminRequestLimit limit =
            new AdminRequestLimit(new AdminProperties(Duration.ofHours(1), 5, 600), mock(), Clock.systemUTC());

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void countsSignInsByAddressAndTheRestByAdmin() {
        assertAllowance("10.0.0.1", 5, "10.0.0.1");

        var admin = new PlatformAdmin(UUID.randomUUID(), "hash");
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(admin, null));

        assertAllowance(admin.id(), 600, "10.0.0.1");
    }

    private void assertAllowance(Object caller, int requests, String address) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(address);
        assertThat(limit.allowanceFor(request))
                .isEqualTo(new AdminRequestLimit.Allowance(caller, requests, Duration.ofMinutes(1)));
    }
}
