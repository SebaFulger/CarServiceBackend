package com.carservice.erasure;

import static com.carservice.support.Bodies.closure;
import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.pushDevice;
import static com.carservice.support.Bodies.refresh;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.signIn;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.PdfFile;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.ShopRows;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Someone deletes their own account: the person goes, the work stays (ADR 0021). */
@IntegrationTest
class AccountDeletionIT {

    private static final String NAME = "Zenobia Vrânceanu";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RowQueue queue;

    @Autowired
    private ErasureJob job;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "MECHANIC", "READ_ONLY"})
    void erasesTheAccountOfEveryRoleAtOnce(String role) {
        Session leaver = shops.addColleague(owner, role, NAME);
        Session phone = shops.signInOnMobile(leaver.email(), leaver.password());
        api.put("/users/me/push-device")
                .as(phone)
                .json(pushDevice("IOS", "phone-" + UUID.randomUUID()))
                .send()
                .expect(204);
        String reset = shops.askForNewPassword(leaver.email());
        String newEmail = Bodies.newEmail();
        String change = shops.askForNewEmail(leaver, newEmail);

        delete(leaver).expect(204);

        api.get("/users/me").as(leaver).send().expectError(401, "UNAUTHENTICATED");
        api.get("/users/me").as(phone).send().expectError(401, "UNAUTHENTICATED");
        api.post("/auth/mobile/refresh")
                .json(refresh(phone.refreshToken()))
                .send()
                .expectError(401, "SESSION_ENDED");
        api.post("/auth/login")
                .json(signIn(leaver.email(), leaver.password()))
                .send()
                .expectError(401, "INVALID_CREDENTIALS");
        api.post("/auth/password-reset/confirm")
                .json(Bodies.passwordReset(reset))
                .send()
                .expectError(404, "LINK_NOT_VALID");
        api.post("/auth/email-change/confirm")
                .json(Bodies.emailConfirmation(change, leaver.password()))
                .send()
                .expectError(404, "LINK_NOT_VALID");
        assertThat(jdbc.sql("SELECT count(*) FROM push_devices WHERE user_id = ?")
                        .param(leaver.userId())
                        .query(Long.class)
                        .single())
                .isZero();
        assertThat(api.get("/users").as(owner).send().expect(200).items("fullName"))
                .hasSize(1);
        assertThat(SharedPostgres.dump()).doesNotContain(leaver.email(), newEmail, NAME);
    }

    @Test
    void leavesTheWorkWithTheShopUnderAnotherName() {
        Session leaver = shops.addColleague(owner, "MECHANIC", NAME);
        UUID car = shops.addVehicle(leaver);
        UUID work = shops.addWork(leaver, car);
        api.post("/service-records")
                .as(leaver)
                .json(with(newWork(car, leaver.userId()), "status", "IN_PROGRESS"))
                .send()
                .expect(201);
        shops.addFile(leaver, car);

        delete(leaver).expect(204);

        for (String page : List.of(
                "/service-records/" + work,
                "/service-records",
                "/attachments?vehicleId=" + car,
                "/audit-log",
                "/offline-copy")) {
            assertThat(api.get(page).as(owner).send().expect(200).text())
                    .as(page)
                    .contains("\"Cont șters\"")
                    .doesNotContain(NAME, leaver.email());
        }
        assertThat(PdfFile.of(api.get("/vehicles/" + car + "/report.pdf")
                                .as(owner)
                                .send()
                                .expect(200)
                                .content())
                        .text())
                .contains("Cont șters")
                .doesNotContain(NAME);
        assertThat(api.get("/audit-log?action=ERASED")
                        .as(owner)
                        .send()
                        .expect(200)
                        .items("subjectId"))
                .containsExactly(leaver.userId().toString());
    }

    @Test
    void speaksTheLanguageOfTheShop() {
        api.put("/shop")
                .as(owner)
                .json(with(shopChange(0), "language", "EN"))
                .send()
                .expect(200);
        Session leaver = shops.addColleague(owner, "MECHANIC", NAME);
        UUID work = shops.addWork(leaver, shops.addVehicle(leaver));

        delete(leaver).expect(204);

        assertThat(api.get("/service-records/" + work)
                        .as(owner)
                        .send()
                        .json()
                        .get("mechanic")
                        .get("fullName")
                        .stringValue())
                .isEqualTo("Deleted account");
    }

    @Test
    void leadsTheLastOwnerToClosingTheShop() {
        shops.addColleague(owner, "MECHANIC");
        Session disabled = shops.addColleague(owner, "OWNER");
        api.put("/users/" + disabled.userId())
                .as(owner)
                .json(with(with(colleagueChange(0), "role", "OWNER"), "active", false))
                .send()
                .expect(200);
        List<String> before = rows.of(owner.shopId());

        delete(owner).expectError(409, "LAST_OWNER");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        api.post("/shop/closure")
                .as(owner)
                .json(closure(owner.password()))
                .send()
                .expect(200);
    }

    @Test
    void keepsOneOfTwoOwnersWhoLeaveAtTheSameMoment() {
        Session second = shops.addColleague(owner, "OWNER");

        List<ApiResponse> answers =
                queue.at("shops", owner.shopId(), List.of(() -> delete(owner), () -> delete(second)));

        answers.getFirst().expect(204);
        answers.getLast().expectError(409, "LAST_OWNER");
        api.get("/users/me").as(second).send().expect(200);
    }

    /** The other one wants to remove the caller, or to make a mechanic of them. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void keepsOneOwnerWhenOneLeavesAndTheOtherIsDemoted(boolean leavesFirst) {
        Session second = shops.addColleague(owner, "OWNER");
        Supplier<ApiResponse> leave = () -> delete(second);
        Supplier<ApiResponse> demote = () -> api.put("/users/" + owner.userId())
                .as(second)
                .json(colleagueChange(0))
                .send();

        List<ApiResponse> answers =
                queue.at("shops", owner.shopId(), leavesFirst ? List.of(leave, demote) : List.of(demote, leave));

        assertThat(answers).extracting(ApiResponse::status).containsOnlyOnce(409);
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM users
                         WHERE shop_id = ? AND role = 'OWNER' AND active AND deleted_at IS NULL""").param(owner.shopId()).query(Long.class).single())
                .isOne();
    }

    @Test
    void asksForThePasswordAndCountsWrongOnesTowardsTheSameLock() {
        Session leaver = shops.addColleague(owner, "MECHANIC");
        List<String> before = rows.of(owner.shopId());

        for (int i = 0; i < 5; i++) {
            delete(leaver, "gresit").expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");
        }
        delete(leaver).expectError(429, "TOO_MANY_ATTEMPTS");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @Test
    void freesTheAddress() {
        Session leaver = shops.addColleague(owner, "MECHANIC");
        delete(leaver).expect(204);

        shops.register(leaver.email(), TestShops.PASSWORD);

        assertThat(shops.signIn(leaver.email(), TestShops.PASSWORD).shopId()).isNotEqualTo(owner.shopId());
    }

    /** Someone who may still take people into the shop would be gone, and their invitations not. */
    @Test
    void withdrawsTheInvitationsTheySent() {
        Session second = shops.addColleague(owner, "OWNER");
        String invitation = shops.invite(second, Bodies.newEmail(), "OWNER");

        delete(second).expect(204);

        api.post("/auth/invitations/accept")
                .json(Bodies.acceptance(invitation))
                .send()
                .expectError(404, "LINK_NOT_VALID");
    }

    /** They lost the role yesterday, so a closure would still be told to them (ADR 0011). There is no address any more. */
    @Test
    void sendsNoWarningToAnAccountThatIsGone() {
        Session former = shops.addColleague(owner, "OWNER");
        api.put("/users/" + former.userId())
                .as(owner)
                .json(colleagueChange(0))
                .send()
                .expect(200);
        delete(former).expect(204);

        api.post("/shop/closure")
                .as(owner)
                .json(closure(owner.password()))
                .send()
                .expect(200);

        assertThat(jdbc.sql("SELECT recipient FROM outgoing_emails WHERE shop_id = ? AND kind = 'SHOP_CLOSED'")
                        .param(owner.shopId())
                        .query(String.class)
                        .list())
                .containsExactly(owner.email());
    }

    /** As a restore of an older backup leaves the row. */
    @Test
    void erasesAgainWhomABackupHasBroughtBack() {
        Session leaver = shops.addColleague(owner, "MECHANIC");
        delete(leaver).expect(204);
        jdbc.sql("""
                        UPDATE users SET email = ?, full_name = ?, password_hash = 'x', active = true, deleted_at = NULL
                         WHERE id = ?""").params(leaver.email(), NAME, leaver.userId()).update();

        job.eraseDue();

        assertThat(SharedPostgres.dump()).doesNotContain(leaver.email(), NAME);
        assertThat(jdbc.sql("SELECT full_name FROM users WHERE id = ?")
                        .param(leaver.userId())
                        .query(String.class)
                        .single())
                .isEqualTo("Cont șters");
        List<String> before = rows.of(owner.shopId());
        job.eraseDue();
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    private ApiResponse delete(Session caller) {
        return delete(caller, caller.password());
    }

    private ApiResponse delete(Session caller, String password) {
        return api.post("/users/me/deletion")
                .as(caller)
                .json(Bodies.accountDeletion(password))
                .send();
    }
}
