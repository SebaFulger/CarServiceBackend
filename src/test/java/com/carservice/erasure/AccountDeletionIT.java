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
import com.carservice.support.Mailbox;
import com.carservice.support.PdfFile;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.ShopRows;
import com.carservice.support.TestShops;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Someone deletes their own account: the person goes, the work stays (ADR 0021). */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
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
    private Mailbox mailbox;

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

    /** It is often about their health. Also what an owner has deleted before, and what is over. */
    @Test
    void leavesNothingOfWhyTheyWereAway() {
        Session leaver = shops.addColleague(owner, "MECHANIC", NAME);
        LocalDate today = LocalDate.now();
        UUID deleted = addTimeOff(leaver, today.plusDays(20), "Zenobia unu");
        addTimeOff(leaver, today.plusDays(30), "Zenobia doi");
        UUID over = addTimeOff(leaver, today.plusDays(40), "Zenobia trei");
        jdbc.sql(
                        "UPDATE appointments SET starts_at = starts_at - interval '50 days', ends_at = ends_at - interval '50 days' WHERE id = ?")
                .param(over)
                .update();
        assertThat(SharedPostgres.dump()).contains("Zenobia unu", "Zenobia doi", "Zenobia trei");

        api.delete("/time-off/" + deleted).as(owner).send().expect(204);
        assertThat(SharedPostgres.dump()).doesNotContain("Zenobia unu");

        delete(leaver).expect(204);
        assertThat(SharedPostgres.dump()).doesNotContain("Zenobia");
    }

    /** The function does it on its own, whoever calls it and whatever was marked as deleted by an older release. */
    @Test
    void takesTheTimeOffAlongInTheDatabase() {
        Session leaver = shops.addColleague(owner, "MECHANIC");
        UUID away = addTimeOff(leaver, LocalDate.now().plusDays(20), "Operație");

        jdbc.sql("SELECT erase_user(?, ?, 'Cont șters', now())")
                .params(owner.shopId(), leaver.userId())
                .query((row, number) -> true)
                .single();

        assertThat(jdbc.sql("SELECT count(*) FROM appointments WHERE id = ?")
                        .param(away)
                        .query(Long.class)
                        .single())
                .isZero();
    }

    private UUID addTimeOff(Session colleague, LocalDate day, String notes) {
        return api.post("/time-off")
                .as(owner)
                .json(Map.of(
                        "mechanicId",
                        colleague.userId(),
                        "fromDay",
                        day.toString(),
                        "toDay",
                        day.toString(),
                        "notes",
                        notes))
                .send()
                .expect(201)
                .id();
    }

    /** The email may be written a day later, and still says when it was. */
    @Test
    void tellsTheOwnersWhoStayWithoutSayingWho() {
        Session second = shops.addColleague(owner, "OWNER");
        Session mechanic = shops.addColleague(owner, "MECHANIC");
        Session disabled = shops.addColleague(owner, "OWNER");
        api.put("/users/" + disabled.userId())
                .as(owner)
                .json(with(with(colleagueChange(0), "role", "OWNER"), "active", false))
                .send()
                .expect(200);
        Session leaver = shops.addColleague(owner, "OWNER", NAME);
        Stream.of(owner, second, mechanic, disabled, leaver)
                .forEach(person -> mailbox.unopened(person.email()).forEach(old -> mailbox.next(person.email())));

        delete(leaver).expect(204);
        jdbc.sql(
                        "UPDATE outgoing_emails SET created_at = '2026-01-31T22:30Z' WHERE shop_id = ? AND kind = 'ACCOUNT_DELETED'")
                .param(owner.shopId())
                .update();

        for (Session stays : List.of(owner, second)) {
            assertThat(mailbox.unopened(stays.email())).hasSize(1);
            assertThat(mailbox.next(stays.email()).text())
                    .contains("Pe 1 februarie 2026", "nu mai poate fi adus înapoi", "„Echipă”")
                    .doesNotContain(
                            NAME, "Zenobia", leaver.email(), leaver.userId().toString());
        }
        for (Session other : List.of(mechanic, disabled, leaver)) {
            assertThat(mailbox.unopened(other.email())).isEmpty();
        }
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

    /** The log knows that there was a change, and must not know of what. An email that still waits names them too. */
    @Test
    void erasesEveryNameTheyHaveHadAndTheEmailsThatStillWait(CapturedOutput log) {
        Session leaver = shops.addColleague(owner, "OWNER", NAME);
        api.put("/users/me")
                .as(leaver)
                .json(with(Bodies.ownChange(0), "fullName", "Yolanda Vrânceanu"))
                .send()
                .expect(200);
        api.put("/users/" + leaver.userId())
                .as(owner)
                .json(with(with(colleagueChange(1), "fullName", "Wanda Vrânceanu"), "role", "OWNER"))
                .send()
                .expect(200);
        String newEmail = Bodies.newEmail();
        api.post("/auth/password-reset")
                .json(Bodies.registration(leaver.email()))
                .send()
                .expect(202);
        api.post("/users/me/email-change")
                .as(leaver)
                .json(Bodies.emailChange(newEmail, leaver.password()))
                .send()
                .expect(202);

        delete(leaver).expect(204);

        assertThat(SharedPostgres.dump()).doesNotContain("Vrânceanu", leaver.email(), newEmail);
        assertThat(log).doesNotContain("Vrânceanu", leaver.email(), newEmail);
    }

    /** Their invitation went to the address that they had this morning, and its row waits for the end of the day. */
    @Test
    void erasesTheAddressTheyHadBeforeToo() {
        Session leaver = shops.addColleague(owner, "MECHANIC", NAME);
        String newEmail = Bodies.newEmail();
        api.post("/auth/email-change/confirm")
                .json(Bodies.emailConfirmation(shops.askForNewEmail(leaver, newEmail), leaver.password()))
                .send()
                .expect(204);

        delete(shops.signIn(newEmail, leaver.password())).expect(204);

        assertThat(SharedPostgres.dump()).doesNotContain(leaver.email(), newEmail);
    }

    /** Whichever comes first, nothing may write the person back. */
    @ParameterizedTest
    @CsvSource({"rename, true", "rename, false", "new address, true", "sign-in, true", "sign-in, false"})
    void staysErasedWhateverHappensAtTheSameMoment(String other, boolean leavesFirst) {
        Session leaver = shops.addColleague(owner, "MECHANIC", NAME);
        String newEmail = Bodies.newEmail();
        Supplier<ApiResponse> request = switch (other) {
            case "rename" ->
                () -> api.put("/users/" + leaver.userId())
                        .as(owner)
                        .json(with(colleagueChange(0), "fullName", "Wanda Vrânceanu"))
                        .send();
            case "new address" -> {
                String link = shops.askForNewEmail(leaver, newEmail);
                yield () -> api.post("/auth/email-change/confirm")
                        .json(Bodies.emailConfirmation(link, leaver.password()))
                        .send();
            }
            default ->
                () -> api.post("/auth/mobile/login")
                        .json(signIn(leaver.email(), leaver.password()))
                        .send();
        };
        Supplier<ApiResponse> leave = () -> delete(leaver).expect(204);

        List<ApiResponse> answers =
                queue.at("users", leaver.userId(), leavesFirst ? List.of(leave, request) : List.of(request, leave));

        assertThat(answers).extracting(ApiResponse::status).allMatch(status -> status < 500);
        assertThat(SharedPostgres.dump()).doesNotContain("Vrânceanu", leaver.email(), newEmail);
        assertThat(jdbc.sql("SELECT count(*) FROM user_sessions WHERE user_id = ?")
                        .param(leaver.userId())
                        .query(Long.class)
                        .single())
                .isZero();
    }

    /** Its row in the list of erasures is all that is left of the shop. */
    @Test
    void erasesOthersAgainAfterTheShopOfAnErasedAccountHasGone() {
        delete(shops.addColleague(owner, "MECHANIC")).expect(204);
        Session neighbour = shops.registerOwner();
        Session back = shops.addColleague(neighbour, "MECHANIC");
        delete(back).expect(204);
        api.post("/shop/closure")
                .as(owner)
                .json(closure(owner.password()))
                .send()
                .expect(200);
        jdbc.sql("UPDATE shops SET closed_at = closed_at - interval '31 days' WHERE id = ?")
                .param(owner.shopId())
                .update();
        job.eraseDue();
        assertThat(rows.of(owner.shopId())).allMatch(row -> row.startsWith("erasures "));
        jdbc.sql("UPDATE users SET email = ?, active = true, deleted_at = NULL WHERE id = ?")
                .params(back.email(), back.userId())
                .update();

        job.eraseDue();

        assertThat(SharedPostgres.dump()).doesNotContain(back.email());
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
