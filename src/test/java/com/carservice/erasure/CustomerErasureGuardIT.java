package com.carservice.erasure;

import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.erasure;
import static com.carservice.support.Bodies.passwordChange;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.signIn;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Mailbox;
import com.carservice.support.Race;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Whoever finds an open session of an owner, or has their password, cannot empty the shop customer by customer. */
@IntegrationTest
class CustomerErasureGuardIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RowQueue queue;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private UUID customer;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        customer = shops.addCustomer(owner, "Casandra Zăpodeanu");
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void erasesNobodyWithoutThePasswordOfTheCaller() {
        List<String> before = rows.of(owner.shopId());

        api.post("/customers/" + customer + "/erasure")
                .as(owner)
                .json(Map.of())
                .send()
                .expectError(400, "VALIDATION_FAILED", "currentPassword REQUIRED");
        erase(owner, "gresit", customer).expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");
        api.delete("/customers/" + customer).as(owner).send().expectError(405, "METHOD_NOT_ALLOWED");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        assertThat(mailbox.unopened(owner.email())).isEmpty();
    }

    @Test
    void takesOnlyTheirOwnPasswordAlsoFromAnotherOwner() {
        Session partner = shops.addColleague(owner, "OWNER");
        api.put("/users/me/password")
                .as(partner)
                .json(passwordChange(partner.password(), "alta-cheie-dinamometrica"))
                .send()
                .expect(204);

        erase(owner, "alta-cheie-dinamometrica", customer)
                .expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");
        erase(owner, owner.password(), customer).expect(204);
    }

    /** With another code than the limit of the day, because it takes a quarter of an hour and not until tomorrow. */
    @Test
    void locksTheAccountAfterFiveWrongPasswords() {
        for (int i = 0; i < 5; i++) {
            erase(owner, "gresit", customer)
                    .expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");
        }

        ApiResponse locked = erase(owner, owner.password(), customer).expectError(429, "TOO_MANY_ATTEMPTS");

        assertThat(Integer.parseInt(locked.header("Retry-After"))).isBetween(880, 900);
        api.post("/auth/login")
                .json(signIn(owner.email(), owner.password()))
                .send()
                .expectError(429, "TOO_MANY_ATTEMPTS");
        api.get("/customers/" + customer).as(owner).send().expect(200);
    }

    @Test
    void doesNotCountAPasswordForSomeoneWhoIsNotThere() {
        Session stranger = shops.registerOwner();
        UUID theirs = shops.addCustomer(stranger, "Dan Rus");
        for (int i = 0; i < 3; i++) {
            erase(owner, "gresit", theirs).expectError(404, "CUSTOMER_NOT_FOUND");
            erase(owner, "gresit", UUID.randomUUID()).expectError(404, "CUSTOMER_NOT_FOUND");
        }

        erase(owner, owner.password(), customer).expect(204);
        // As after an answer that was lost on the way.
        erase(owner, owner.password(), customer).expectError(404, "CUSTOMER_NOT_FOUND");

        assertThat(mailbox.unopened(owner.email())).hasSize(1);
        assertThat(mailbox.unopened(stranger.email())).isEmpty();
        assertThat(erasedIn(owner)).isOne();
    }

    @Test
    void erasesFiveInTwentyFourHours() {
        Session neighbour = shops.registerOwner();
        erase(owner, owner.password(), customer).expect(204);
        clock.advance(Duration.ofHours(1));
        owner = shops.signIn(owner.email(), owner.password());
        for (int i = 0; i < 4; i++) {
            shops.eraseCustomer(owner, shops.addCustomer(owner, "Dan Rus"));
        }
        UUID sixth = shops.addCustomer(owner, "Dan Rus");

        ApiResponse refused = erase(owner, owner.password(), sixth).expectError(429, "RATE_LIMITED");

        // Until the first one is a day old, not the last one.
        assertThat(Integer.parseInt(refused.header("Retry-After"))).isBetween(82_700, 82_800);
        api.get("/customers/" + sixth).as(owner).send().expect(200);
        // The password was right, so nothing is locked.
        shops.signIn(owner.email(), owner.password());
        Session signedInAgain = shops.signIn(neighbour.email(), neighbour.password());
        shops.eraseCustomer(signedInAgain, shops.addCustomer(signedInAgain, "Dan Rus"));

        clock.advance(Duration.ofHours(23));
        owner = shops.signIn(owner.email(), owner.password());
        UUID seventh = shops.addCustomer(owner, "Dan Rus");
        erase(owner, owner.password(), sixth).expect(204);
        erase(owner, owner.password(), seventh).expectError(429, "RATE_LIMITED");
    }

    /**
     * By two owners, because six passwords of one person at once are already one too many for the lock. In several rounds,
     * because the six do not always come close enough to each other to show that they no longer take turns.
     */
    @Test
    void erasesFiveOfSixAtTheSameMoment() {
        Session partner = shops.addColleague(owner, "OWNER");
        for (int round = 0; round < 10; round++) {
            List<Supplier<ApiResponse>> calls = Stream.of(owner, partner, owner, partner, owner, partner)
                    .map(caller -> {
                        UUID person = shops.addCustomer(owner, "Dan Rus");
                        return (Supplier<ApiResponse>) () -> erase(caller, caller.password(), person);
                    })
                    .toList();

            List<ApiResponse> answers = Race.between(calls);

            assertThat(answers).extracting(ApiResponse::status).containsExactlyInAnyOrder(204, 204, 204, 204, 204, 429);
            answers.stream()
                    .filter(answer -> answer.status() == 429)
                    .forEach(answer -> answer.expectError(429, "RATE_LIMITED"));
            assertThat(erasedIn(owner)).isEqualTo(5);
            startANewDay();
        }
    }

    private void startANewDay() {
        jdbc.sql("DELETE FROM erasures WHERE shop_id = ?").param(owner.shopId()).update();
    }

    @Test
    void erasesNobodyIfThePasswordChangesMeanwhile() {
        List<ApiResponse> answers = queue.at(
                "users",
                owner.userId(),
                List.of(
                        () -> api.put("/users/me/password")
                                .as(owner)
                                .json(passwordChange(owner.password(), "alta-cheie-dinamometrica"))
                                .send(),
                        () -> erase(owner, owner.password(), customer)));

        answers.getFirst().expect(204);
        answers.getLast().expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");
        assertThat(erasedIn(owner)).isZero();
    }

    @Test
    void erasesNobodyForSomeoneWhoLosesTheRoleMeanwhile() {
        Session partner = shops.addColleague(owner, "OWNER");

        List<ApiResponse> answers = queue.at(
                "shops",
                owner.shopId(),
                List.of(
                        () -> api.put("/users/" + owner.userId())
                                .as(partner)
                                .json(colleagueChange(0))
                                .send(),
                        () -> erase(owner, owner.password(), customer)));

        answers.getFirst().expect(200);
        answers.getLast().expectError(403, "FORBIDDEN");
        assertThat(erasedIn(owner)).isZero();
    }

    /** Also one whom somebody has deactivated just before, and although the shop was suspended before it was sent. */
    @Test
    void tellsEveryOwnerButNotWhomItWasAbout() {
        Session partner = shops.addColleague(owner, "OWNER", "Vlad Stănescu");
        Session mechanic = shops.addColleague(owner, "MECHANIC");
        api.put("/users/" + partner.userId())
                .as(owner)
                .json(with(with(colleagueChange(0), "role", "OWNER"), "active", false))
                .send()
                .expect(200);
        erase(owner, owner.password(), customer).expect(204);
        jdbc.sql("UPDATE shops SET status = 'SUSPENDED' WHERE id = ?")
                .param(owner.shopId())
                .update();

        for (Session told : List.of(owner, partner)) {
            assertThat(mailbox.unopened(told.email())).singleElement().satisfies(mail -> {
                assertThat(mail.subject()).isEqualTo("Un client a fost șters definitiv din CarService");
                assertThat(mail.text())
                        .contains("„Atelier Nord”", "ajutor@carservice.test")
                        .doesNotContain("Zăpodeanu", "0700 000 102", "ana.pop@client.test", customer.toString())
                        .doesNotContain("Moldovan", owner.email());
            });
        }
        assertThat(mailbox.unopened(mechanic.email())).isEmpty();
    }

    @Test
    void writesInTheLanguageOfTheShop() {
        api.put("/shop").as(owner).json(shopChange(0)).send().expect(200);

        erase(owner, owner.password(), customer).expect(204);

        assertThat(mailbox.unopened(owner.email())).singleElement().satisfies(mail -> {
            assertThat(mail.subject()).isEqualTo("A customer was erased for good in CarService");
            assertThat(mail.text()).contains("\"Atelier Nord Plus\"").doesNotContain("Zăpodeanu");
        });
    }

    private ApiResponse erase(Session caller, String password, UUID person) {
        return api.post("/customers/" + person + "/erasure")
                .as(caller)
                .json(erasure(password))
                .send();
    }

    private long erasedIn(Session someone) {
        return jdbc.sql("SELECT count(*) FROM erasures WHERE shop_id = ? AND kind = 'CUSTOMER'")
                .param(someone.shopId())
                .query(Long.class)
                .single();
    }
}
