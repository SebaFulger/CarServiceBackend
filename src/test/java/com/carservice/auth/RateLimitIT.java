package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@IntegrationTest
@TestPropertySource(
        properties = {
            "app.rate-limits.registrations-per-hour=2",
            "app.rate-limits.sign-ins-per-minute=4",
            "app.rate-limits.refreshes-per-minute=3",
            "app.rate-limits.other-per-minute=5"
        })
class RateLimitIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    /** All tests here share one address, and after an hour every counter is full again. */
    @BeforeEach
    void startWithFullCounters() {
        clock.advance(Duration.ofHours(1));
    }

    @Test
    void limitsRegistrationsWhateverAddressTheRequestClaims() {
        shops.registerOwner();
        shops.registerOwner();

        ApiResponse refused = api.post("/auth/register")
                .header("X-Forwarded-For", "203.0.113.9")
                .json(Map.of())
                .send()
                .expectError(429, "RATE_LIMITED");

        assertThat(refused.header("Retry-After")).isEqualTo("1800");
        clock.advance(Duration.ofMinutes(30));
        shops.registerOwner();
    }

    @Test
    void limitsSignInsOnTheWebAndOnThePhoneTogether() {
        Session owner = shops.registerOwner();
        shops.signIn(owner.email(), owner.password());
        shops.signInOnMobile(owner.email(), owner.password());
        shops.signInOnMobile(owner.email(), owner.password());

        api.post("/auth/login").json(Map.of()).send().expectError(429, "RATE_LIMITED");
    }

    @Test
    void limitsRefreshes() {
        for (int i = 0; i < 3; i++) {
            api.post("/auth/mobile/refresh")
                    .json(Map.of("refreshToken", "unknown"))
                    .send()
                    .expectError(401, "SESSION_ENDED");
        }

        api.post("/auth/mobile/refresh").json(Map.of()).send().expectError(429, "RATE_LIMITED");
    }

    @Test
    void limitsASignedInUserWithoutHoldingUpColleagues() {
        Session owner = shops.registerOwner();
        Session colleague = shops.addColleague(owner, "MECHANIC");
        for (int i = 0; i < 4; i++) {
            api.get("/shop").as(owner).send().expect(200);
        }

        ApiResponse refused = api.get("/shop").as(owner).send().expectError(429, "RATE_LIMITED");

        assertThat(refused.header("Retry-After")).isEqualTo("12");
        api.get("/shop").as(colleague).send().expect(200);
    }
}
