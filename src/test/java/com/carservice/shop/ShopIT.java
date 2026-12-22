package com.carservice.shop;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.Team;
import com.carservice.support.TestShops;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class ShopIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void replacesTheDetailsAndClearsWhatIsLeftOut() {
        Session owner = shops.registerOwner();

        JsonNode filled = update(
                        owner,
                        Map.of(
                                "name", "Service Auto Sud",
                                "taxId", "RO12345678",
                                "phone", "0744 118 203",
                                "address", "Strada Fabricii 12",
                                "city", "Cluj-Napoca",
                                "version", 0))
                .expect(200)
                .json();
        assertThat(filled.get("city").stringValue()).isEqualTo("Cluj-Napoca");
        assertThat(filled.get("version").intValue()).isEqualTo(1);
        assertThat(api.get("/shop").as(owner).send().expect(200).json()).isEqualTo(filled);

        JsonNode cleared = update(owner, Map.of("name", "Service Auto Sud", "phone", " ", "version", 1))
                .expect(200)
                .json();
        assertThat(cleared.propertyNames())
                .containsExactlyInAnyOrder("id", "name", "currency", "timeZone", "updatedAt", "version");
    }

    @Test
    void letsOnlyOwnersChangeTheDetails() {
        Team team = shops.registerTeam();

        api.get("/shop").as(team.mechanic()).send().expect(200);
        api.get("/shop").as(team.readOnly()).send().expect(200);
        update(team.mechanic(), Map.of("name", "x", "version", 0)).expectError(403, "FORBIDDEN");
        update(team.readOnly(), Map.of("name", "x", "version", 0)).expectError(403, "FORBIDDEN");
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        Session owner = shops.registerOwner();
        update(owner, Map.of("name", "Prima", "version", 0)).expect(200);

        update(owner, Map.of("name", "A doua", "version", 0)).expectError(409, "STALE_VERSION");
    }

    @Test
    void namesEveryWrongField() {
        update(shops.registerOwner(), Map.of("taxId", "x".repeat(21), "phone", "sună-mă", "city", "x".repeat(81)))
                .expectError(
                        400,
                        "VALIDATION_FAILED",
                        "city TOO_LONG",
                        "name REQUIRED",
                        "phone INVALID_FORMAT",
                        "taxId TOO_LONG",
                        "version REQUIRED");
    }

    @Test
    void closesASuspendedShopAtOnceAndSaysWhyOnlyAfterThePassword() {
        Session owner = shops.registerOwner();
        jdbc.sql("UPDATE shops SET status = 'SUSPENDED' WHERE id = ?")
                .param(owner.shopId())
                .update();

        api.get("/shop").as(owner).send().expectError(401, "UNAUTHENTICATED");
        api.post("/auth/login")
                .json(Map.of("email", owner.email(), "password", "gresit"))
                .send()
                .expectError(401, "INVALID_CREDENTIALS");
        api.post("/auth/login")
                .json(Map.of("email", owner.email(), "password", owner.password()))
                .send()
                .expectError(403, "SHOP_SUSPENDED");
    }

    private ApiResponse update(Session caller, Map<String, Object> details) {
        return api.put("/shop").as(caller).json(details).send();
    }
}
