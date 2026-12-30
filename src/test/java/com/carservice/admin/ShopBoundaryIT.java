package com.carservice.admin;

import static com.carservice.support.Bodies.acceptance;
import static com.carservice.support.Bodies.closure;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.refresh;
import static com.carservice.support.Bodies.signIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.Team;
import com.carservice.support.TestAdmins;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** What an attacker tries at the border between platform and shop, and what is left open in a suspended one. */
@IntegrationTest
class ShopBoundaryIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestAdmins admins;

    @Autowired
    private ShopRows rows;

    @Test
    void takesNoTokenOfOneKindForAnother() {
        Session owner = shops.registerOwner();
        Session phone = shops.signInOnMobile(owner.email(), owner.password());
        String admin = admins.signIn();

        api.post("/auth/mobile/refresh").json(refresh(admin)).send().expectError(401, "SESSION_ENDED");
        for (String wrong : List.of(phone.refreshToken(), admin + "x", admin.substring(1), "")) {
            api.get("/admin/shops")
                    .header("Authorization", "Bearer " + wrong)
                    .send()
                    .expectError(401, "UNAUTHENTICATED");
        }
        api.get("/admin/shops?access_token=" + admin).send().expectError(401, "UNAUTHENTICATED");
        api.get("/admin/shops")
                .header("Cookie", "refresh_token=" + admin)
                .send()
                .expectError(401, "UNAUTHENTICATED");
    }

    @Test
    void leavesNoWayIntoASuspendedShop() {
        Team team = shops.registerTeam();
        Session owner = team.owner();
        List<Session> phones = List.of(owner, team.mechanic(), team.readOnly()).stream()
                .map(person -> shops.signInOnMobile(person.email(), person.password()))
                .toList();
        String invited = shops.invite(owner, newEmail(), "MECHANIC");
        String token = admins.signIn();

        change(token, "suspend", owner).expect(200);

        for (Session phone : phones) {
            api.get("/users/me").as(phone).send().expectError(401, "UNAUTHENTICATED");
            api.post("/auth/mobile/refresh")
                    .json(refresh(phone.refreshToken()))
                    .send()
                    .expectError(401, "SESSION_ENDED");
            api.post("/auth/mobile/login")
                    .json(signIn(phone.email(), "gresit"))
                    .send()
                    .expectError(401, "INVALID_CREDENTIALS");
            api.post("/auth/mobile/login")
                    .json(signIn(phone.email(), phone.password()))
                    .send()
                    .expectError(403, "SHOP_SUSPENDED");
        }
        api.post("/auth/invitations/lookup").json(link(invited)).send().expectError(404, "LINK_NOT_VALID");
        api.post("/auth/invitations/accept").json(acceptance(invited)).send().expectError(404, "LINK_NOT_VALID");

        change(token, "reactivate", owner).expect(200);

        // What was open before stays over, also when the shop is back.
        for (Session phone : phones) {
            api.get("/users/me").as(phone).send().expectError(401, "UNAUTHENTICATED");
            api.post("/auth/mobile/refresh")
                    .json(refresh(phone.refreshToken()))
                    .send()
                    .expectError(401, "SESSION_ENDED");
        }
    }

    /** Otherwise an admin could ask which shop a person belongs to, letter by letter. */
    @Test
    void findsAShopByNothingButItsName() {
        Session owner = shops.registerOwner();
        String customer = "Zefira-" + UUID.randomUUID();
        shops.addVehicle(owner, shops.addCustomer(owner, customer));
        String header = "Bearer " + admins.signIn();

        for (String wanted : List.of(owner.email(), customer, owner.userId().toString())) {
            assertThat(api.get("/admin/shops?q=" + wanted)
                            .header("Authorization", header)
                            .send()
                            .expect(200)
                            .items("id"))
                    .as(wanted)
                    .isEmpty();
        }
    }

    @Test
    void closesNothingForAMechanicWhoKnowsThePasswordOfTheOwner() {
        Team team = shops.registerTeam();
        List<String> before = rows.of(team.owner().shopId());

        for (Session someone : List.of(team.mechanic(), team.readOnly())) {
            api.post("/shop/closure")
                    .as(someone)
                    .json(closure(team.owner().password()))
                    .send()
                    .expectError(403, "FORBIDDEN");
        }

        assertThat(rows.of(team.owner().shopId())).isEqualTo(before);
    }

    private ApiResponse change(String token, String change, Session owner) {
        String header = "Bearer " + token;
        int version = api.get("/admin/shops?size=100")
                .header("Authorization", header)
                .send()
                .expect(200)
                .json()
                .get("items")
                .valueStream()
                .filter(shop ->
                        shop.get("id").stringValue().equals(owner.shopId().toString()))
                .findFirst()
                .orElseThrow()
                .get("version")
                .intValue();
        return api.post("/admin/shops/" + owner.shopId() + "/" + change)
                .header("Authorization", header)
                .json(Map.of("reason", "Trimite spam", "version", version))
                .send();
    }
}
