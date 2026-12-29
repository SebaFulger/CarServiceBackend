package com.carservice.user;

import static com.carservice.support.Bodies.acceptance;
import static com.carservice.support.Bodies.invitation;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer.Mail;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class InvitationIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void bringsSomeoneIntoTheTeamWithAPasswordOfTheirOwn() {
        Session owner = shops.registerOwner();
        String email = newEmail();

        JsonNode invited =
                invite(owner, email.toUpperCase(), "READ_ONLY").expect(201).json();

        assertThat(invited.propertyNames()).containsExactlyInAnyOrder("id", "email", "role", "createdAt", "expiresAt");
        assertThat(invited.get("email").stringValue()).isEqualTo(email);
        assertThat(Duration.between(instant(invited, "createdAt"), instant(invited, "expiresAt")))
                .isEqualTo(Duration.ofDays(7));
        assertThat(api.get("/invitations")
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("items")
                        .get(0))
                .isEqualTo(invited);
        Mail mail = mailbox.next(email);
        assertThat(mail.subject()).isEqualTo("Ai fost invitat în CarService");
        assertThat(mail.text())
                .contains("Service-ul „Atelier Nord” te invită")
                .containsPattern("\nhttps://carservice\\.test/accept-invitation#[A-Za-z0-9_-]{64}\n");
        String token = mail.text().replaceAll("(?s).*#(\\S+).*", "$1");

        assertThat(lookUp(token).expect(200).text())
                .isEqualTo("{\"shopName\":\"Atelier Nord\",\"email\":\"%s\",\"role\":\"READ_ONLY\"}".formatted(email));
        lookUp(token).expect(200);
        accept(token).expect(204);

        Session colleague = shops.signIn(email, TestShops.PASSWORD);
        assertThat(colleague.shopId()).isEqualTo(owner.shopId());
        assertThat(api.get("/users/" + colleague.userId())
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("role")
                        .stringValue())
                .isEqualTo("READ_ONLY");
        assertThat(api.get("/invitations").as(owner).send().expect(200).items("id"))
                .isEmpty();
        accept(token).expectError(404, "LINK_NOT_VALID");
        lookUp(token).expectError(404, "LINK_NOT_VALID");
    }

    @Test
    void replacesAnInvitationWhenTheSameAddressIsInvitedAgain() {
        Session owner = shops.registerOwner();
        String email = newEmail();
        String first = shops.invite(owner, email, "OWNER");
        String second = shops.invite(owner, email, "MECHANIC");

        assertThat(api.get("/invitations").as(owner).send().expect(200).items("role"))
                .containsExactly("MECHANIC");
        accept(first).expectError(404, "LINK_NOT_VALID");
        accept(second).expect(204);
    }

    /** Not dropped without a word, because by then the invitation from before would be gone. */
    @Test
    void refusesAFourthInvitationWithinTheHourAndKeepsTheThird() {
        Session owner = shops.registerOwner();
        String email = newEmail();
        shops.invite(owner, email, "MECHANIC");
        shops.invite(owner, email, "MECHANIC");
        String third = shops.invite(owner, email, "READ_ONLY");

        ApiResponse refused = invite(owner, email, "OWNER").expectError(429, "RATE_LIMITED");

        assertThat(Integer.parseInt(refused.header("Retry-After"))).isBetween(3_500, 3_600);
        assertThat(api.get("/invitations").as(owner).send().expect(200).items("role"))
                .containsExactly("READ_ONLY");
        lookUp(third).expect(200);
        invite(owner, newEmail(), "MECHANIC").expect(201);
        lookUp(shops.invite(shops.registerOwner(), email, "MECHANIC")).expect(200);
        accept(third).expect(204);
    }

    @Test
    void stopsALinkWhenItsInvitationIsWithdrawn() {
        Session owner = shops.registerOwner();
        String token = shops.invite(owner, newEmail(), "MECHANIC");
        String id =
                api.get("/invitations").as(owner).send().expect(200).items("id").getFirst();

        api.delete("/invitations/" + id).as(owner).send().expect(204);

        accept(token).expectError(404, "LINK_NOT_VALID");
        api.delete("/invitations/" + id).as(owner).send().expectError(404, "INVITATION_NOT_FOUND");
        String neverSent =
                invite(owner, newEmail(), "MECHANIC").expect(201).id().toString();
        api.delete("/invitations/" + neverSent).as(owner).send().expect(204);
    }

    @Test
    void keepsAnExpiredInvitationInTheListButNotItsLink() {
        Session owner = shops.registerOwner();
        String token = shops.invite(owner, newEmail(), "MECHANIC");
        clock.advance(Duration.ofDays(7));

        lookUp(token).expectError(404, "LINK_NOT_VALID");
        accept(token).expectError(404, "LINK_NOT_VALID");
        Session later = shops.signIn(owner.email(), owner.password());
        assertThat(api.get("/invitations").as(later).send().expect(200).items("id"))
                .hasSize(1);
    }

    @Test
    void tellsTheOwnerNothingAboutAnAccountInAnotherShop() {
        Session owner = shops.registerOwner();
        Session elsewhere = shops.registerOwner();

        ApiResponse taken = invite(owner, elsewhere.email(), "MECHANIC").expect(201);
        ApiResponse free = invite(owner, newEmail(), "MECHANIC").expect(201);

        assertThat(taken.json().propertyNames()).isEqualTo(free.json().propertyNames());
        assertThat(taken.headers().map().keySet())
                .isEqualTo(free.headers().map().keySet());
        Mail mail = mailbox.next(elsewhere.email());
        assertThat(mail.subject()).isEqualTo("Invitație în CarService pentru o adresă care are deja cont");
        assertThat(mail.text()).contains("„Atelier Nord”").doesNotContain("#");
        assertThat(api.get("/invitations").as(owner).send().expect(200).items("email"))
                .contains(elsewhere.email());
    }

    @Test
    void refusesAnAddressFromTheSameShop() {
        Session owner = shops.registerOwner();
        Session colleague = shops.addColleague(owner, "MECHANIC");

        invite(owner, colleague.email(), "OWNER").expectError(409, "EMAIL_TAKEN", "email TAKEN");

        assertThat(mailbox.unopened(colleague.email())).isEmpty();
    }

    @Test
    void saysThatTheAddressIsTakenOnlyToWhoeverHasTheLink() {
        Session owner = shops.registerOwner();
        String email = newEmail();
        String token = shops.invite(owner, email, "MECHANIC");
        shops.register(email, TestShops.PASSWORD);

        accept(token).expectError(409, "EMAIL_TAKEN", "email TAKEN");

        lookUp(token).expect(200);
    }

    @Test
    void keepsTheNameOfAShopInItsPlace() {
        Session owner = shops.registerOwner();
        api.put("/shop")
                .as(owner)
                .json(with(shopChange(0), "name", "Nord\n\nContul tău e blocat {token}"))
                .send()
                .expect(200);
        String email = newEmail();
        invite(owner, email, "MECHANIC").expect(201);

        assertThat(mailbox.next(email).text()).contains("The shop \"Nord Contul tău e blocat {token}\" invites you");
    }

    private ApiResponse invite(Session owner, String email, String role) {
        return api.post("/invitations")
                .as(owner)
                .json(with(invitation(email), "role", role))
                .send();
    }

    private ApiResponse lookUp(String token) {
        return api.post("/auth/invitations/lookup").json(link(token)).send();
    }

    private ApiResponse accept(String token) {
        return api.post("/auth/invitations/accept").json(acceptance(token)).send();
    }

    private static Instant instant(JsonNode body, String property) {
        return Instant.parse(body.get(property).stringValue());
    }
}
