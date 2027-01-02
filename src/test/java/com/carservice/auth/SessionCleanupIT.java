package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Sha256;
import com.carservice.message.Messenger;
import com.carservice.support.ApiClient;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class SessionCleanupIT {

    @Autowired
    private SessionCleanup cleanup;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private Messenger messenger;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void deletesExpiredSessionsWithTheirTokensInEveryShop() {
        Session one = shops.registerOwner();
        Session other = shops.registerOwner();
        clock.advance(Duration.ofDays(90));
        Session recent = shops.signIn(one.email(), one.password());

        cleanup.deleteEnded();

        assertThat(sessionsOf(one.shopId())).isEqualTo(1);
        assertThat(tokensOf(one.shopId())).isEqualTo(1);
        assertThat(sessionsOf(other.shopId())).isZero();
        assertThat(tokensOf(other.shopId())).isZero();
        api.get("/shop").as(recent).send().expect(200);
    }

    @Test
    void deletesASessionThatWasSignedOutAndKeepsTheOpenOne() {
        Session open = shops.registerOwner();
        Session signedOut = shops.signInOnMobile(open.email(), open.password());
        Map<String, String> oldToken = Map.of("refreshToken", signedOut.refreshToken());
        api.post("/auth/mobile/logout").json(oldToken).send().expect(204);

        cleanup.deleteEnded();

        assertThat(sessionsOf(open.shopId())).isEqualTo(1);
        assertThat(tokensOf(open.shopId())).isEqualTo(1);
        api.get("/shop").as(open).send().expect(200);
        api.get("/shop").as(signedOut).send().expectError(401, "UNAUTHENTICATED");
        api.post("/auth/mobile/refresh").json(oldToken).send().expectError(401, "SESSION_ENDED");
    }

    @Test
    void forgetsSignInAttemptsOnceTheLockIsOver() {
        String email = Bodies.newEmail();
        api.post("/auth/login")
                .json(Map.of("email", email, "password", "gresit"))
                .send()
                .expectError(401, "INVALID_CREDENTIALS");
        assertThat(countersOf(email)).isEqualTo(1);

        clock.advance(Duration.ofMinutes(14));
        cleanup.deleteEnded();
        assertThat(countersOf(email)).isEqualTo(1);

        clock.advance(Duration.ofMinutes(1));
        cleanup.deleteEnded();
        assertThat(countersOf(email)).isZero();
    }

    /** The mail server is away for longer than a link lives, and the nightly cleanup falls into that time. */
    @Test
    void keepsALinkWhoseEmailIsStillWaiting() {
        Session owner = shops.registerOwner();
        String newAddress = Bodies.newEmail();
        api.post("/users/me/email-change")
                .as(owner)
                .json(Bodies.emailChange(newAddress, owner.password()))
                .send()
                .expect(202);
        clock.advance(Duration.ofHours(2));

        cleanup.deleteEnded();

        api.post("/auth/email-change/confirm")
                .json(Bodies.emailConfirmation(mailbox.nextToken(newAddress), owner.password()))
                .send()
                .expect(204);
        shops.signIn(newAddress, owner.password());
    }

    @Test
    void deletesLinksThatNobodyHasUsedADayAfterTheyExpired() {
        Session owner = shops.registerOwner();
        shops.askForNewPassword(owner.email());

        clock.advance(Duration.ofHours(24));
        cleanup.deleteEnded();
        assertThat(linksOf(owner.shopId())).isEqualTo(1);

        clock.advance(Duration.ofHours(1));
        cleanup.deleteEnded();
        assertThat(linksOf(owner.shopId())).isZero();
    }

    @Test
    void deletesShareLinksThatNoLongerWork() {
        Session owner = shops.registerOwner();
        UUID car = shops.addVehicle(owner);
        api.post("/share-links").as(owner).json(Bodies.newShareLink(car)).send().expect(201);
        shops.share(owner, car);

        clock.advance(Duration.ofDays(7));
        cleanup.deleteEnded();

        assertThat(count("SELECT count(*) FROM share_links WHERE shop_id = ?", owner.shopId()))
                .isEqualTo(1);
    }

    /** The links in them end with them. */
    @Test
    void forgetsWhatCustomersWereToldAfterTwoYearsInEveryShop() {
        List<Session> owners = List.of(shops.registerOwner(), shops.registerOwner());
        List<String> tokens = owners.stream()
                .map(owner -> {
                    UUID ana = shops.addCustomer(owner, "Ana Pop");
                    return messenger.sendALink(owner.shopId(), ana, shops.addVehicle(owner, ana));
                })
                .toList();

        clock.advance(Duration.ofDays(729));
        cleanup.deleteEnded();
        for (String token : tokens) {
            api.post("/messages/link/lookup").json(Bodies.link(token)).send().expect(200);
        }
        clock.advance(Duration.ofDays(3));
        cleanup.deleteEnded();
        for (String token : tokens) {
            api.post("/messages/link/lookup").json(Bodies.link(token)).send().expectError(404, "LINK_NOT_VALID");
        }
    }

    /** A link works for 7 days, and the owner sees for 30 more that nobody has answered. */
    @Test
    void forgetsWhoHasNotAnsweredAnInvitationThirtyDaysAfterItExpiredInEveryShop() {
        Session one = shops.registerOwner();
        Session other = shops.registerOwner();
        shops.invite(one, Bodies.newEmail(), "MECHANIC");
        shops.invite(other, Bodies.newEmail(), "MECHANIC");

        clock.advance(Duration.ofDays(37).minusMinutes(1));
        String stillOpen = Bodies.newEmail();
        one = shops.signIn(one.email(), one.password());
        shops.invite(one, stillOpen, "MECHANIC");
        cleanup.deleteEnded();
        assertThat(api.get("/invitations").as(one).send().expect(200).items("email"))
                .hasSize(2);
        assertThat(invitationsOf(other.shopId())).isEqualTo(1);

        clock.advance(Duration.ofMinutes(2));
        cleanup.deleteEnded();
        assertThat(api.get("/invitations").as(one).send().expect(200).items("email"))
                .hasSize(1)
                .first()
                .hasToString(stillOpen);
        assertThat(invitationsOf(other.shopId())).isZero();
    }

    /** For as long as a phone may still repeat them. */
    @Test
    void forgetsTheKeysOfRequestsAfterThirtyDaysInEveryShop() {
        Session one = shops.registerOwner();
        Session other = shops.registerOwner();
        createCustomerWithAKey(one);
        createCustomerWithAKey(other);
        clock.advance(Duration.ofDays(29));
        createCustomerWithAKey(shops.signIn(one.email(), one.password()));

        cleanup.deleteEnded();
        assertThat(keysOf(one.shopId())).isEqualTo(2);

        clock.advance(Duration.ofDays(1).plusMinutes(1));
        cleanup.deleteEnded();
        assertThat(keysOf(one.shopId())).isEqualTo(1);
        assertThat(keysOf(other.shopId())).isZero();
    }

    /** For somebody without a vehicle there is no customer whom an erasure could find. */
    @Test
    void forgetsNamesWithoutACustomerThirtyDaysAfterTheirAppointmentInEveryShop() {
        clock.moveTo(Instant.parse("2027-01-10T08:00:00Z"));
        Session one = shops.registerOwner();
        Session other = shops.registerOwner();
        UUID first = bookStranger(one, "2027-01-12");
        UUID next = bookStranger(one, "2027-01-13");
        UUID elsewhere = bookStranger(other, "2027-01-12");

        clock.moveTo(Instant.parse("2027-02-11T08:59:00Z"));
        cleanup.deleteEnded();
        assertThat(contactOf(first)).isEqualTo("Ion Popescu 0744 123 456 Fratele lui Dan");

        // Thirty days after 11:00 in Bucharest.
        clock.moveTo(Instant.parse("2027-02-11T09:01:00Z"));
        cleanup.deleteEnded();
        assertThat(contactOf(first)).isEmpty();
        assertThat(contactOf(elsewhere)).isEmpty();
        assertThat(contactOf(next)).isEqualTo("Ion Popescu 0744 123 456 Fratele lui Dan");
    }

    /** Why a colleague was away. What was noted about a visit of a car stays with the car. */
    @Test
    void forgetsWhySomebodyWasAwayThirtyDaysLater() {
        clock.moveTo(Instant.parse("2027-01-10T08:00:00Z"));
        Session owner = shops.registerOwner();
        UUID away = api.post("/time-off")
                .as(owner)
                .json(Map.of("fromDay", "2027-01-11", "toDay", "2027-01-12", "notes", "Operație"))
                .send()
                .expect(201)
                .id();
        UUID visit = api.post("/appointments")
                .as(owner)
                .json(Map.of(
                        "day", "2027-01-12",
                        "startTime", "10:00",
                        "endTime", "11:00",
                        "status", "CONFIRMED",
                        "vehicleId", shops.addVehicle(owner),
                        "notes", "Zgomot la frânare"))
                .send()
                .expect(201)
                .id();

        // The last day ends at midnight in Bucharest.
        clock.moveTo(Instant.parse("2027-02-11T21:59:00Z"));
        cleanup.deleteEnded();
        assertThat(contactOf(away)).isEqualTo("Operație");
        clock.moveTo(Instant.parse("2027-02-11T22:01:00Z"));
        cleanup.deleteEnded();

        assertThat(contactOf(away)).isEmpty();
        assertThat(contactOf(visit)).isEqualTo("Zgomot la frânare");
    }

    private UUID bookStranger(Session owner, String day) {
        return api.post("/appointments")
                .as(owner)
                .json(Map.of(
                        "day", day,
                        "startTime", "10:00",
                        "endTime", "11:00",
                        "status", "CONFIRMED",
                        "contactName", "Ion Popescu",
                        "contactPhone", "0744 123 456",
                        "notes", "Fratele lui Dan"))
                .send()
                .expect(201)
                .id();
    }

    private String contactOf(UUID appointment) {
        return jdbc.sql("SELECT concat_ws(' ', contact_name, contact_phone, notes) FROM appointments WHERE id = ?")
                .param(appointment)
                .query(String.class)
                .single();
    }

    private void createCustomerWithAKey(Session owner) {
        api.post("/customers")
                .as(owner)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .json(Bodies.newCustomer())
                .send()
                .expect(201);
    }

    private long keysOf(UUID shop) {
        return count("SELECT count(*) FROM request_keys WHERE shop_id = ?", shop);
    }

    private long invitationsOf(UUID shop) {
        return count("SELECT count(*) FROM invitations WHERE shop_id = ?", shop);
    }

    private long linksOf(UUID shop) {
        return count("SELECT count(*) FROM account_links WHERE shop_id = ?", shop);
    }

    private long sessionsOf(UUID shop) {
        return count("SELECT count(*) FROM user_sessions WHERE shop_id = ?", shop);
    }

    private long tokensOf(UUID shop) {
        return count("SELECT count(*) FROM refresh_tokens WHERE shop_id = ?", shop);
    }

    private long countersOf(String email) {
        return count("SELECT count(*) FROM login_throttles WHERE email_hash = ?", Sha256.hex(email));
    }

    private long count(String sql, Object parameter) {
        return jdbc.sql(sql).param(parameter).query(Long.class).single();
    }
}
