package com.carservice.vehicle;

import static com.carservice.support.Bodies.vehicleChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Team;
import com.carservice.support.TestShops;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** ADR 0014: leaving out a mileage that is known is refused, or two changes would do what one may not. */
@IntegrationTest
class MileageRuleIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Test
    void doesNotLetAMechanicLowerTheMileageInTwoSaves() {
        Team team = shops.registerTeam();
        UUID car = shops.addVehicle(team.owner());

        api.put("/vehicles/" + car)
                .as(team.mechanic())
                .json(with(vehicleChange(0), "mileageKm", null))
                .send()
                .expectError(409, "MILEAGE_CONFLICT", "mileageKm OUT_OF_ORDER");

        assertThat(api.get("/vehicles/" + car)
                        .as(team.owner())
                        .send()
                        .expect(200)
                        .json()
                        .get("mileageKm")
                        .intValue())
                .isEqualTo(125_000);
    }
}
