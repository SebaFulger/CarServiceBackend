package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Health and metrics have no sign-in, so only these three may answer, and only on their own port. */
@IntegrationTest
class ManagementPortIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health/liveness", "/actuator/health/readiness"})
    void saysThatTheApiIsUpAndNothingElse(String probe) {
        assertThat(api.atTheManagementPort("GET", probe).send().expect(200).text())
                .isEqualTo("{\"status\":\"UP\"}");
    }

    /** Even for an owner who is signed in, so no part of the API can be used around the proxy and the rate limits. */
    @ParameterizedTest
    @CsvSource({
        "GET,  /",
        "GET,  /error",
        "GET,  /actuator",
        "GET,  /actuator/",
        "GET,  /actuator/health",
        "GET,  /actuator/health/db",
        "GET,  /actuator/health/readiness/db",
        "GET,  /actuator/env",
        "GET,  /actuator/heapdump",
        "GET,  /actuator/metrics",
        "POST, /actuator/loggers/ROOT",
        "POST, /actuator/shutdown",
        "GET,  /api/v1/vehicles",
        "POST, /api/v1/auth/login",
        "GET,  /api/v1/auth/csrf",
        "GET,  /v3/api-docs",
        "POST, /logout"
    })
    void refusesEverythingElse(String method, String path) {
        Session owner = shops.registerOwner();

        api.atTheManagementPort(method, path).send().expect(401);
        api.atTheManagementPort(method, path).as(owner).send().expect(401);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/actuator",
                "/actuator/health",
                "/actuator/health/liveness",
                "/actuator/health/readiness",
                "/actuator/prometheus"
            })
    void refusesTheSamePathsOnThePortOfTheApi(String path) {
        api.outsideTheApi("GET", path).send().expectError(401, "UNAUTHENTICATED");
        api.outsideTheApi("GET", path).as(shops.registerOwner()).send().expectError(403, "FORBIDDEN");
    }

    @Test
    void measuresTheRouteOfARequestAndNotWhoOrWhatItWasAbout() {
        Session owner = shops.registerOwner();
        UUID vehicle = shops.addVehicle(owner);
        api.get("/vehicles/" + vehicle).as(owner).send().expect(200);
        api.get("/vehicles/SM77MET").as(owner).send().expect(400);
        api.get("/vehicles?q=SM77MET").as(owner).send().expect(200);
        api.get("/customers/" + owner.email()).as(owner).send().expect(404);

        String metrics = api.atTheManagementPort("GET", "/actuator/prometheus")
                .send()
                .expect(200)
                .text();

        assertThat(metrics)
                .containsPattern("http_server_requests_seconds_bucket\\{.*uri=\"/api/v1/vehicles/\\{id}\",le=\"0.3\"}")
                .contains(
                        "hikaricp_connections_active", "jvm_memory_used_bytes", "logback_events_total{level=\"error\"}")
                .doesNotContain("SM77MET", "@", "spring_security")
                .doesNotContainPattern("[0-9a-f]{8}-[0-9a-f]{4}-");
    }
}
