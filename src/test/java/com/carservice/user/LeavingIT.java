package com.carservice.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** What an owner leaves behind, seen from the sides that a single removal does not show (ADR 0012). */
@IntegrationTest
class LeavingIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Mailbox mailbox;

    /** Whoever sent the newest link answers for it. */
    @Test
    void keepsAnInvitationThatAnotherOwnerHasSentAgain() {
        Session owner = shops.registerOwner();
        Session leaving = shops.addColleague(owner, "OWNER");
        String email = Bodies.newEmail();
        shops.invite(leaving, email, "MECHANIC");
        String newest = shops.invite(owner, email, "MECHANIC");

        remove(owner, leaving);

        lookUp(newest).expect(200);
    }

    @Test
    void endsAnInvitationThatWasSentAgainByWhoeverLeaves() {
        Session owner = shops.registerOwner();
        Session leaving = shops.addColleague(owner, "OWNER");
        String email = Bodies.newEmail();
        shops.invite(owner, email, "MECHANIC");
        String newest = shops.invite(leaving, email, "MECHANIC");

        remove(owner, leaving);

        lookUp(newest).expectError(404, "LINK_NOT_VALID");
    }

    @Test
    void doesNotReviveInvitationsWhenAnOwnerIsLetBackIn() {
        Session owner = shops.registerOwner();
        Session colleague = shops.addColleague(owner, "OWNER");
        String link = shops.invite(colleague, Bodies.newEmail(), "OWNER");

        setActive(owner, colleague.userId(), false, 0);
        setActive(owner, colleague.userId(), true, 1);

        lookUp(link).expectError(404, "LINK_NOT_VALID");
    }

    /** Whoever took over an account must not be able to stop the warning by removing it at once. */
    @Test
    void tellsTheOldAddressEvenIfTheAccountIsGoneBeforeTheEmailLeaves() {
        Session owner = shops.registerOwner();
        Session colleague = shops.addColleague(owner, "MECHANIC");
        String link = shops.askForNewEmail(colleague, Bodies.newEmail());
        api.post("/auth/email-change/confirm")
                .json(Bodies.emailConfirmation(link, colleague.password()))
                .send()
                .expect(204);

        remove(owner, colleague);

        assertThat(mailbox.next(colleague.email()).subject()).isEqualTo("Adresa contului tău CarService s-a schimbat");
    }

    private void remove(Session owner, Session colleague) {
        api.delete("/users/" + colleague.userId()).as(owner).send().expect(204);
    }

    private void setActive(Session owner, UUID colleague, boolean active, int version) {
        api.put("/users/" + colleague)
                .as(owner)
                .json(Map.of("fullName", "Ioana Rusu", "role", "OWNER", "active", active, "version", version))
                .send()
                .expect(200);
    }

    private ApiResponse lookUp(String token) {
        return api.post("/auth/invitations/lookup").json(Bodies.link(token)).send();
    }
}
