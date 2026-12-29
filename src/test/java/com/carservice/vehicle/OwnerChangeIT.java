package com.carservice.vehicle;

import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.Team;
import com.carservice.support.TestShops;
import java.util.List;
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

    @Autowired
    private ShopRows rows;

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

    /** A bill is out of the shop. Correcting only the vehicle would hide that it names the wrong customer. */
    @Test
    void letsOnlyAnOwnerCorrectTheCustomerOfAnInvoice() {
        Team team = shops.registerTeam();
        UUID ana = shops.addCustomer(team.owner(), "Ana Pop");
        UUID vlad = shops.addCustomer(team.owner(), "Vlad Câmpean");
        UUID car = shops.addVehicle(team.owner(), ana);
        UUID finished = shops.addWork(team.owner(), car);
        UUID invoiced = addInvoice(team.owner(), car);
        List<String> before = rows.of(team.owner().shopId());

        assertForbidden(team.mechanic(), car, ownerChange(vlad, "CORRECTION", 0));
        assertForbidden(team.mechanic(), car, Map.of("mode", "CORRECTION", "version", 0));

        assertThat(rows.of(team.owner().shopId())).isEqualTo(before);
        change(team.owner(), car, ownerChange(vlad, "CORRECTION", 0));
        for (String corrected :
                List.of("/vehicles/" + car, "/service-records/" + finished, "/service-records/" + invoiced)) {
            assertThat(customerOf(team.owner(), corrected)).as(corrected).isEqualTo(vlad);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"TRANSFER", "CORRECTION"})
    void letsOnlyAnOwnerGiveAnInvoiceItsFirstCustomer(String mode) {
        Team team = shops.registerTeam();
        UUID ana = shops.addCustomer(team.owner(), "Ana Pop");
        UUID billed = shops.addVehicle(team.owner());
        addInvoice(team.owner(), billed);
        UUID unbilled = shops.addVehicle(team.owner());
        UUID work = shops.addWork(team.owner(), unbilled);

        assertForbidden(team.mechanic(), billed, ownerChange(ana, mode, 0));
        change(team.mechanic(), unbilled, ownerChange(ana, mode, 0));

        assertThat(customerOf(team.owner(), "/service-records/" + work)).isEqualTo(ana);
        change(team.owner(), billed, ownerChange(ana, mode, 0));
    }

    /** None of these changes who an invoice is for. */
    @Test
    void letsAMechanicChangeTheOwnerWhereNoInvoiceIsConcerned() {
        Team team = shops.registerTeam();
        UUID ana = shops.addCustomer(team.owner(), "Ana Pop");
        UUID vlad = shops.addCustomer(team.owner(), "Vlad Câmpean");
        UUID dan = shops.addCustomer(team.owner(), "Dan Rus");
        UUID car = shops.addVehicle(team.owner(), ana);
        UUID invoiced = addInvoice(team.owner(), car);

        change(team.mechanic(), car, ownerChange(ana, "CORRECTION", 0));
        int version = get(team.owner(), "/vehicles/" + car).get("version").intValue();
        change(team.mechanic(), car, ownerChange(vlad, "TRANSFER", version));
        change(team.mechanic(), car, ownerChange(dan, "CORRECTION", version + 1));

        assertThat(customerOf(team.owner(), "/vehicles/" + car)).isEqualTo(dan);
        assertThat(customerOf(team.owner(), "/service-records/" + invoiced)).isEqualTo(ana);
    }

    private UUID addInvoice(Session owner, UUID car) {
        return api.post("/service-records")
                .as(owner)
                .json(with(newWork(car, owner.userId()), "status", "INVOICED"))
                .send()
                .expect(201)
                .id();
    }

    private void assertForbidden(Session caller, UUID car, Object body) {
        api.put("/vehicles/" + car + "/customer").as(caller).json(body).send().expectError(403, "FORBIDDEN");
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
