package com.carservice.erasure;

import static com.carservice.support.Bodies.acceptance;
import static com.carservice.support.Bodies.closure;
import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.invitation;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.passwordReset;
import static com.carservice.support.Bodies.refresh;
import static com.carservice.support.Bodies.settingsChange;
import static com.carservice.support.Bodies.signIn;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.message.Messenger;
import com.carservice.storage.StorageCleaner;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer.Mail;
import com.carservice.support.Mailbox;
import com.carservice.support.Race;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.SharedStorage;
import com.carservice.support.ShopRows;
import com.carservice.support.Team;
import com.carservice.support.TestClock;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class ShopClosureIT {

    private static final Duration THIRTY_DAYS = Duration.ofDays(30);
    private static final String SUBJECT = "Service-ul tău din CarService a fost închis";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RowQueue queue;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private ErasureJob job;

    @Autowired
    private StorageCleaner storage;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void letsNobodyInAnyMoreAndSaysWhyOnlyAfterThePassword() {
        Team team = shops.registerTeam();
        Session owner = team.owner();
        Session phone = shops.signInOnMobile(owner.email(), owner.password());
        String shared = shops.share(owner, shops.addVehicle(owner));
        String invited = shops.invite(owner, newEmail(), "MECHANIC");
        Session elsewhere = shops.registerOwner();

        Instant before = clock.instant();
        ApiResponse closed = close(owner).expect(200);

        assertThat(erasedAfter(closed))
                .isBetween(before.plus(THIRTY_DAYS), clock.instant().plus(THIRTY_DAYS));
        for (Session old : List.of(owner, team.mechanic(), team.readOnly(), phone)) {
            api.get("/users/me").as(old).send().expectError(401, "UNAUTHENTICATED");
        }
        api.post("/auth/mobile/refresh")
                .json(refresh(phone.refreshToken()))
                .send()
                .expectError(401, "SESSION_ENDED");
        assertThat(openSessionsOf(owner.shopId())).isZero();
        signInAs(owner, "gresit").expectError(401, "INVALID_CREDENTIALS");
        signInAs(owner, owner.password()).expectError(403, "SHOP_CLOSED");
        signInAs(team.mechanic(), owner.password()).expectError(403, "SHOP_CLOSED");
        api.post("/share/report").json(link(shared)).send().expectError(404, "LINK_NOT_VALID");
        api.post("/share/report.pdf").json(link(shared)).send().expectError(404, "LINK_NOT_VALID");
        api.post("/auth/invitations/lookup").json(link(invited)).send().expectError(404, "LINK_NOT_VALID");
        api.post("/auth/invitations/accept").json(acceptance(invited)).send().expectError(404, "LINK_NOT_VALID");
        api.get("/shop").as(elsewhere).send().expect(200);
    }

    @Test
    void keepsTheShopOpenAfterAWrongPassword() {
        Team team = shops.registerTeam();
        List<String> before = rows.of(team.owner().shopId());

        api.post("/shop/closure")
                .as(team.owner())
                .json(closure("gresit"))
                .send()
                .expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");

        assertThat(rows.of(team.owner().shopId())).isEqualTo(before);
        // They count towards the lock of the account.
        for (int i = 0; i < 4; i++) {
            api.post("/shop/closure").as(team.owner()).json(closure("gresit")).send();
        }
        close(team.owner()).expectError(429, "TOO_MANY_ATTEMPTS");
        api.get("/shop").as(team.mechanic()).send().expect(200);
    }

    /** Also one whom somebody has deactivated just before, and whatever else they were sent. */
    @Test
    void tellsEveryOwnerWithTheDate() {
        Session owner = shops.registerOwner();
        Session partner = shops.addColleague(owner, "OWNER");
        Session mechanic = shops.addColleague(owner, "MECHANIC");
        api.put("/users/" + partner.userId())
                .as(owner)
                .json(with(with(colleagueChange(0), "role", "OWNER"), "active", false))
                .send()
                .expect(200);
        for (int i = 0; i < 4; i++) {
            api.post("/auth/password-reset")
                    .json(Map.of("email", owner.email()))
                    .send()
                    .expect(202);
        }
        mailbox.unopened(owner.email()).forEach(mail -> mailbox.next(owner.email()));

        Instant erasedAfter = erasedAfter(close(owner).expect(200));

        String day = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.of("ro", "RO"))
                .withZone(ZoneId.of("Europe/Bucharest"))
                .format(erasedAfter);
        for (Session told : List.of(owner, partner)) {
            assertThat(mailbox.unopened(told.email())).singleElement().satisfies(mail -> {
                assertThat(mail.subject()).isEqualTo(SUBJECT);
                assertThat(mail.text()).contains("„Atelier Nord”", "Până pe " + day, "ajutor@carservice.test");
            });
        }
        assertThat(mailbox.unopened(mechanic.email())).extracting(Mail::subject).doesNotContain(SUBJECT);
    }

    /** ADR 0012: a closed shop takes nobody in, but a link for a password belongs to the person. */
    @Test
    void sendsNoInvitationAnyMoreButStillALinkForAPassword() {
        Session owner = shops.registerOwner();
        String invited = newEmail();
        api.post("/invitations").as(owner).json(invitation(invited)).send().expect(201);

        close(owner).expect(200);

        assertThat(mailbox.unopened(invited)).isEmpty();
        mailbox.next(owner.email());
        api.post("/auth/password-reset/confirm")
                .json(passwordReset(shops.askForNewPassword(owner.email())))
                .send()
                .expect(204);
        signInAs(owner, "alta-cheie-dinamometrica").expectError(403, "SHOP_CLOSED");
    }

    @Test
    void closesOnceWhenTwoOwnersDoItAtTheSameMoment() {
        Session owner = shops.registerOwner();
        Session partner = shops.addColleague(owner, "OWNER");

        List<ApiResponse> answers = Race.between(() -> close(owner), () -> close(partner));

        assertThat(answers).extracting(ApiResponse::status).containsExactlyInAnyOrder(200, 401);
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE shop_id = ? AND action = 'CLOSED'")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isOne();
        assertThat(mailbox.unopened(partner.email())).hasSize(1);
    }

    /** Otherwise that session would be back when the shop is opened again. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void leavesNoSessionOfSomeoneWhoSignsInMeanwhile(boolean signInFirst) {
        Session owner = shops.registerOwner();
        Supplier<ApiResponse> signIn = () -> signInAs(owner, owner.password());
        Supplier<ApiResponse> close = () -> close(owner);

        List<ApiResponse> answers =
                queue.at("users", owner.userId(), signInFirst ? List.of(signIn, close) : List.of(close, signIn));

        assertThat(answers.get(signInFirst ? 0 : 1).status()).isIn(200, 403);
        answers.get(signInFirst ? 1 : 0).expect(200);
        assertThat(openSessionsOf(owner.shopId())).isZero();
    }

    @Test
    void keepsEverythingForThirtyDaysAndThenNothing() {
        Team team = shops.registerTeam();
        Session owner = team.owner();
        fill(owner);
        Session neighbour = shops.registerOwner();
        fill(neighbour);
        close(owner).expect(200);
        mailbox.next(owner.email());
        List<String> closed = rows.of(owner.shopId());
        List<String> neighbours = new ArrayList<>(rows.of(neighbour.shopId()));
        int files = SharedStorage.objectsOf(owner.shopId()).size();
        assertThat(files).isEqualTo(4);

        clock.advance(THIRTY_DAYS.minusDays(1));
        job.eraseDue();
        assertThat(rows.of(owner.shopId())).isEqualTo(closed);
        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(files);

        clock.advance(Duration.ofDays(2));
        job.eraseDue();
        storage.deleteDue();

        // Only what a restore of an older backup has to know, for the shop and for the customer it had erased itself.
        assertThat(SharedPostgres.dump()
                        .lines()
                        .filter(line -> line.contains(owner.shopId().toString())))
                .extracting(line -> line.split("\t")[1])
                .containsExactlyInAnyOrder("SHOP", "CUSTOMER");
        assertThat(SharedStorage.objectsOf(owner.shopId())).isEmpty();
        // By now the files that it had deleted are gone as well.
        neighbours.removeIf(row -> row.startsWith("stored_object_deletions"));
        assertThat(rows.of(neighbour.shopId())).isEqualTo(neighbours);
        signInAs(owner, owner.password()).expectError(401, "INVALID_CREDENTIALS");
        // The address is free again.
        shops.register(owner.email(), TestShops.PASSWORD);
    }

    /** A platform admin can do that until the last moment. */
    @Test
    void erasesNothingOfAShopThatWasOpenedAgain() {
        Session owner = shops.registerOwner();
        close(owner).expect(200);
        reopen(owner);
        clock.advance(THIRTY_DAYS.plusDays(1));

        job.eraseDue();

        clock.reset();
        signInAs(owner, owner.password()).expect(200);
        // The email was still waiting, and would no longer be true.
        assertThat(mailbox.unopened(owner.email())).isEmpty();
    }

    private void reopen(Session owner) {
        jdbc.sql("UPDATE shops SET status = 'ACTIVE', closed_at = NULL WHERE id = ?")
                .param(owner.shopId())
                .update();
    }

    /** At least one row in every table that a shop can have rows in, and in the storage a file of every kind. */
    private void fill(Session owner) {
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        UUID car = shops.addVehicle(owner, customer);
        shops.addWork(owner, car);
        shops.addMaintenance(owner, car, shops.addTemplate(owner));
        shops.addFile(owner, car);
        UUID deleted = shops.addFile(owner, car);
        api.delete("/attachments/" + deleted).as(owner).send().expect(204);
        for (int i = 0; i < 2; i++) {
            api.put("/uploads/logo")
                    .as(owner)
                    .file("image/png", TestFiles.png())
                    .send()
                    .expect(200);
        }
        shops.addAppointment(owner);
        shops.addTimeOff(owner);
        api.put("/shop/settings").as(owner).json(settingsChange(-1)).send().expect(200);
        messenger.sendALink(owner.shopId(), customer, car);
        // The texts are a draft here, so nobody can accept them.
        jdbc.sql("""
                        INSERT INTO terms_acceptances (id, shop_id, user_id, version, accepted_at)
                        VALUES (gen_random_uuid(), ?, ?, '2027-02-01', now())""").params(owner.shopId(), owner.userId()).update();
        shops.share(owner, car);
        shops.askForNewPassword(owner.email());
        api.post("/invitations").as(owner).json(invitation(newEmail())).send().expect(201);
        UUID erased = api.post("/customers")
                .as(owner)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .json(newCustomer())
                .send()
                .expect(201)
                .id();
        assertThat(tablesWith(owner.shopId())).isEqualTo(tablesOfShops());
        shops.eraseCustomer(owner, erased);
        mailbox.next(owner.email());
    }

    private List<String> tablesWith(UUID shop) {
        return rows.of(shop).stream()
                .map(row -> row.substring(0, row.indexOf(' ')))
                .distinct()
                .sorted()
                .toList();
    }

    /** Except the one that only an erasure fills. */
    private List<String> tablesOfShops() {
        return jdbc.sql("""
                        SELECT table_name FROM information_schema.columns
                        WHERE table_schema = 'public' AND column_name = 'shop_id' AND table_name <> 'erasures'
                        UNION SELECT 'shops' ORDER BY 1""").query(String.class).list();
    }

    private ApiResponse close(Session owner) {
        return api.post("/shop/closure")
                .as(owner)
                .json(closure(owner.password()))
                .send();
    }

    private ApiResponse signInAs(Session someone, String password) {
        return api.post("/auth/login").json(signIn(someone.email(), password)).send();
    }

    private static Instant erasedAfter(ApiResponse closed) {
        return Instant.parse(closed.json().get("erasedAfter").stringValue());
    }

    private long openSessionsOf(UUID shop) {
        return jdbc.sql("SELECT count(*) FROM user_sessions WHERE shop_id = ? AND revoked_at IS NULL")
                .param(shop)
                .query(Long.class)
                .single();
    }
}
