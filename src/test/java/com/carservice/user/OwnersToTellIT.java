package com.carservice.user;

import static com.carservice.support.Bodies.acceptance;
import static com.carservice.support.Bodies.closure;
import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer.Mail;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** A thief would first get rid of the other owners, so that nobody hears what comes next. */
@IntegrationTest
class OwnersToTellIT {

    private static final String CLOSED = "Service-ul tău din CarService a fost închis";
    private static final String ERASED = "Un client a fost șters definitiv din CarService";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    private Session owner;
    private List<Session> told;
    private List<Session> notTold;

    @BeforeEach
    void changeTheTeam() {
        owner = shops.registerOwner();
        Session second = shops.addColleague(owner, "OWNER");
        Session third = shops.addColleague(owner, "OWNER");
        Session deactivated = shops.addColleague(owner, "OWNER");
        Session demoted = shops.addColleague(owner, "OWNER");
        Session promotedAndDemoted = shops.addColleague(owner, "MECHANIC");
        Session removedLately = shops.addColleague(owner, "OWNER");
        Session removedLongAgo = shops.addColleague(owner, "OWNER");
        Session mechanic = shops.addColleague(owner, "MECHANIC");

        remove(removedLongAgo);
        advance(Duration.ofDays(2));
        remove(removedLately);
        advance(Duration.ofDays(28));
        change(demoted, "MECHANIC", true, 0);
        change(promotedAndDemoted, "OWNER", true, 0);
        change(promotedAndDemoted, "MECHANIC", true, 1);
        change(deactivated, "OWNER", false, 0);
        change(mechanic, "MECHANIC", false, 0);
        advance(Duration.ofDays(1));

        told = List.of(owner, second, third, deactivated, demoted, promotedAndDemoted, removedLately);
        notTold = List.of(removedLongAgo, mechanic);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void hearThatACustomerIsErased() {
        shops.eraseCustomer(owner, shops.addCustomer(owner, "Ana Pop"));

        assertThatTheRightOnesGot(ERASED);
    }

    @Test
    void hearThatTheShopIsClosed() {
        api.post("/shop/closure")
                .as(owner)
                .json(closure(owner.password()))
                .send()
                .expect(200);

        assertThatTheRightOnesGot(CLOSED);
    }

    /** With a second row in the same shop, and the same address in it. */
    @Test
    void hearItOnceIfTheyWereRemovedAndInvitedAgain() {
        Session removed = told.getLast();
        String invited = shops.invite(owner, removed.email(), "OWNER");
        api.post("/auth/invitations/accept").json(acceptance(invited)).send().expect(204);

        shops.eraseCustomer(owner, shops.addCustomer(owner, "Ana Pop"));

        assertThatTheRightOnesGot(ERASED);
    }

    private void assertThatTheRightOnesGot(String subject) {
        for (Session person : told) {
            assertThat(mailbox.unopened(person.email()))
                    .extracting(Mail::subject)
                    .containsExactly(subject);
        }
        for (Session person : notTold) {
            assertThat(mailbox.unopened(person.email())).isEmpty();
        }
    }

    private void advance(Duration time) {
        clock.advance(time);
        owner = shops.signIn(owner.email(), owner.password());
    }

    private void remove(Session colleague) {
        api.delete("/users/" + colleague.userId()).as(owner).send().expect(204);
    }

    private void change(Session colleague, String role, boolean active, int version) {
        api.put("/users/" + colleague.userId())
                .as(owner)
                .json(with(with(colleagueChange(version), "role", role), "active", active))
                .send()
                .expect(200);
    }
}
