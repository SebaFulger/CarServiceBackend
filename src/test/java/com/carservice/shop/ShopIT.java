package com.carservice.shop;

import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.util.Map;
import java.util.UUID;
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

        ApiResponse answer =
                update(owner, with(shopChange(0), "email", "Atelier@Nord.test")).expect(200);
        JsonNode filled = answer.json();
        assertThat(filled.get("email").stringValue()).isEqualTo("atelier@nord.test");
        assertThat(filled.get("website").stringValue()).isEqualTo("https://nord.test/service");
        assertThat(answer.text()).contains("\"labourRate\":180.50,");
        assertThat(filled.get("language").stringValue()).isEqualTo("EN");
        assertThat(filled.get("reportFooter").stringValue()).isEqualTo("Garanție 12 luni");
        assertThat(filled.get("city").stringValue()).isEqualTo("Cluj-Napoca");
        assertThat(filled.get("version").intValue()).isEqualTo(1);
        assertThat(api.get("/shop").as(owner).send().expect(200).json()).isEqualTo(filled);

        JsonNode me = api.get("/users/me").as(owner).send().expect(200).json().get("shop");
        assertThat(me.get("language").stringValue()).isEqualTo("EN");
        assertThat(me.get("labourRate").decimalValue()).isEqualByComparingTo("180.5");

        JsonNode cleared = update(owner, with(details("Service Auto Sud", "RON", 1), "phone", " "))
                .expect(200)
                .json();
        assertThat(cleared.propertyNames())
                .containsExactlyInAnyOrder("id", "name", "currency", "timeZone", "language", "updatedAt", "version");
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        Session owner = shops.registerOwner();
        update(owner, details("Prima", "RON", 0)).expect(200);

        update(owner, details("A doua", "RON", 0)).expectError(409, "STALE_VERSION");
    }

    @Test
    void changesTheCurrencyOnlyUntilTheFirstAmount() {
        Session owner = shops.registerOwner();
        update(owner, details("Atelier", "EUR", 0)).expect(200);
        UUID work = shops.addWork(owner, shops.addVehicle(owner));

        update(owner, details("Atelier", "RON", 1)).expectError(409, "CURRENCY_LOCKED");
        assertThat(api.get("/shop").as(owner).send().json().get("currency").stringValue())
                .isEqualTo("EUR");
        update(owner, details("Atelier Nou", "EUR", 1)).expect(200);

        api.delete("/service-records/" + work).as(owner).send().expect(204);
        update(owner, details("Atelier Nou", "RON", 2)).expect(200);
    }

    @Test
    void namesEveryWrongField() {
        update(shops.registerOwner(), Map.of("taxId", "x".repeat(21), "phone", "sună-mă", "city", "x".repeat(81)))
                .expectError(
                        400,
                        "VALIDATION_FAILED",
                        "city TOO_LONG",
                        "currency REQUIRED",
                        "language REQUIRED",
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

    private static Map<String, Object> details(String name, String currency, int version) {
        return Map.of("name", name, "currency", currency, "language", "RO", "version", version);
    }

    private ApiResponse update(Session caller, Map<String, Object> details) {
        return api.put("/shop").as(caller).json(details).send();
    }
}
