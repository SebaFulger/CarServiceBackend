package com.carservice.vehicle;

import static com.carservice.support.Bodies.ownerChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Owners of a vehicle that a simple sale does not show (ADR 0014). */
@IntegrationTest
class OwnerChangeIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    /** Only work that names nobody goes to the next owner. The rest is someone else's bill. */
    @ParameterizedTest
    @ValueSource(strings = {"TRANSFER", "CORRECTION"})
    void leavesWorkWithItsCustomerWhenTheVehicleHadNoOwnerInBetween(String mode) {
        Session owner = shops.registerOwner();
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID vlad = shops.addCustomer(owner, "Vlad Câmpean");
        UUID car = shops.addVehicle(owner, ana);
        UUID ofAna = shops.addWork(owner, car);
        change(owner, car, Map.of("mode", "TRANSFER", "version", 0));
        UUID ofNobody = shops.addWork(owner, car);

        change(owner, car, ownerChange(vlad, mode, 1));

        assertThat(customerOf(owner, "/service-records/" + ofAna)).isEqualTo(ana);
        assertThat(customerOf(owner, "/service-records/" + ofNobody)).isEqualTo(vlad);
    }

    @Test
    void givesAVehicleToAnArchivedCustomerWithoutBringingThemBack() {
        Session owner = shops.registerOwner();
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID car = shops.addVehicle(owner);
        api.post("/customers/" + ana + "/archive").as(owner).send().expect(200);

        change(owner, car, ownerChange(ana, "TRANSFER", 0));

        assertThat(customerOf(owner, "/vehicles/" + car)).isEqualTo(ana);
        assertThat(get(owner, "/customers/" + ana).has("archivedAt")).isTrue();
        assertThat(get(owner, "/customers").get("totalItems").intValue()).isZero();
    }

    private void change(Session caller, UUID car, Object body) {
        api.put("/vehicles/" + car + "/customer").as(caller).json(body).send().expect(200);
    }

    private UUID customerOf(Session caller, String path) {
        return UUID.fromString(get(caller, path).get("customer").get("id").stringValue());
    }

    private JsonNode get(Session caller, String path) {
        return api.get(path).as(caller).send().expect(200).json();
    }
}
