package com.carservice.push;

import static com.carservice.support.Bodies.accountDeletion;
import static com.carservice.support.Bodies.closure;
import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.passwordChange;
import static com.carservice.support.Bodies.pushDevice;
import static com.carservice.support.Bodies.refresh;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.with;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.PushServer;
import com.carservice.support.Race;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Who hears of a new job, and who does not any more (ADR 0019). */
@IntegrationTest
class PushIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private RowQueue queue;

    @Autowired
    private PushServer server;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private Session mechanic;
    private Session phone;
    private UUID car;
    private String address;

    @BeforeEach
    void signInOnThePhone() {
        owner = shops.registerOwner();
        mechanic = shops.addColleague(owner, "MECHANIC");
        phone = shops.signInOnMobile(mechanic.email(), mechanic.password());
        car = shops.addVehicle(owner);
        address = newAddress();
        register(phone, "ANDROID", address);
    }

    @AfterEach
    void takeEverythingAgain() {
        clock.reset();
        server.answer(200, "{}");
    }

    @Test
    void tellsAMechanicThatSomeoneHasGivenThemWork() {
        UUID work = addWork(owner, mechanic, "DRAFT");

        await().untilAsserted(() -> assertThat(server.messagesTo(address)).hasSize(1));
        assertThat(server.messagesTo(address).getFirst().json().get("message").get("data"))
                .hasToString("{\"path\":\"/service-records/" + work + "\"}");
        assertThat(server.messagesTo(address).getFirst().text())
                .contains("\"title\":\"CarService\"", "\"body\":\"Ai o lucrare nouă\"");
    }

    @Test
    void speaksTheLanguageOfTheShopAndKnowsIPhones() {
        String iPhone = newAddress();
        register(phone, "IOS", iPhone);
        api.put("/shop")
                .as(owner)
                .json(with(shopChange(0), "language", "EN"))
                .send()
                .expect(200);

        addWork(owner, mechanic, "IN_PROGRESS");

        await().untilAsserted(() -> assertThat(server.messagesTo(iPhone)).hasSize(1));
        assertThat(server.messagesTo(iPhone).getFirst().text()).contains("You have a new job");
        assertThat(server.messagesTo(address)).as("the address from before").isEmpty();
    }

    @Test
    void tellsWhoeverGetsWorkThatSomebodyElseHad() {
        UUID work = addWork(owner, owner, "IN_PROGRESS");
        Map<String, Object> change = with(workChange(mechanic.userId(), 0), "status", "IN_PROGRESS");

        api.put("/service-records/" + work).as(owner).json(change).send().expect(200);
        // It is theirs already.
        api.put("/service-records/" + work)
                .as(owner)
                .json(with(with(change, "version", 1), "description", "Altceva"))
                .send()
                .expect(200);

        assertMessagesAfterOneMoreJob(2);
    }

    /** What an owner types up in the evening, and what someone does themselves. */
    @Test
    void tellsNobodyWhatIsNoNews() {
        addWork(owner, mechanic, "DONE");
        addWork(owner, mechanic, "INVOICED");
        addWork(mechanic, mechanic, "DRAFT");

        assertMessagesAfterOneMoreJob(1);
    }

    @Test
    void tellsOnceWhateverAPhoneRepeats() {
        String key = UUID.randomUUID().toString();
        Map<String, Object> work = with(newWork(car, mechanic.userId()), "status", "DRAFT");
        for (int i = 0; i < 3; i++) {
            api.post("/service-records")
                    .as(owner)
                    .header("Idempotency-Key", key)
                    .json(work)
                    .send()
                    .expect(201);
        }

        assertMessagesAfterOneMoreJob(2);
    }

    /** Nothing has to be taken back, whoever ends the session. */
    @ParameterizedTest
    @ValueSource(strings = {"signing out", "removal", "deactivation", "another password", "a stolen token", "closure"})
    void forgetsThePhoneWithItsSession(String end) {
        switch (end) {
            case "signing out" ->
                api.post("/auth/mobile/logout")
                        .json(refresh(phone.refreshToken()))
                        .send()
                        .expect(204);
            case "removal" ->
                api.delete("/users/" + mechanic.userId()).as(owner).send().expect(204);
            case "deactivation" ->
                api.put("/users/" + mechanic.userId())
                        .as(owner)
                        .json(with(colleagueChange(0), "active", false))
                        .send()
                        .expect(200);
            case "a stolen token" -> {
                String next = api.post("/auth/mobile/refresh")
                        .json(refresh(phone.refreshToken()))
                        .send()
                        .expect(200)
                        .json()
                        .get("refreshToken")
                        .stringValue();
                api.post("/auth/mobile/refresh").json(refresh(next)).send().expect(200);
                api.post("/auth/mobile/refresh")
                        .json(refresh(phone.refreshToken()))
                        .send()
                        .expect(401);
            }
            case "closure" ->
                api.post("/shop/closure")
                        .as(owner)
                        .json(closure(owner.password()))
                        .send()
                        .expect(200);
            default ->
                api.put("/users/me/password")
                        .as(mechanic)
                        .json(passwordChange(mechanic.password(), "alta-cheie-dinamometrica"))
                        .send()
                        .expect(204);
        }

        assertThat(rowsOf(address)).isZero();
    }

    /** On both of theirs, and with nothing in it about the car, its owner or the work. */
    @Test
    void tellsEveryPhoneOfThePersonAndNothingAboutAnyone() {
        String second = newAddress();
        register(shops.signInOnMobile(mechanic.email(), mechanic.password()), "IOS", second);
        car = shops.addVehicle(owner, shops.addCustomer(owner, "Pătrașcu Aurel"));
        String plate = api.get("/vehicles/" + car)
                .as(owner)
                .send()
                .json()
                .get("licensePlate")
                .stringValue();

        addWork(owner, mechanic, "DRAFT");

        for (String phoneOfTheirs : List.of(address, second)) {
            await().untilAsserted(() -> assertThat(server.messagesTo(phoneOfTheirs))
                    .hasSize(1)
                    .allSatisfy(message -> assertThat(message.headers() + message.text())
                            .doesNotContain(plate, "Pătrașcu", "Aurel", "distribuția", "Ioana", "Atelier")));
        }
    }

    /** Of eleven, the one that has not registered for the longest time hears nothing. */
    @Test
    void tellsTenPhonesOfOnePersonAndNoMore() {
        List<String> newer = Stream.generate(PushIT::newAddress).limit(10).toList();
        newer.forEach(each -> register(shops.signInOnMobile(mechanic.email(), mechanic.password()), "ANDROID", each));

        assertMessagesAfterOneMoreJob(0);

        newer.forEach(each ->
                await().untilAsserted(() -> assertThat(server.messagesTo(each)).hasSize(1)));
    }

    @Test
    void tellsNobodyOfAChangeThatWasRefused() {
        UUID work = addWork(owner, owner, "DRAFT");
        Map<String, Object> change = with(workChange(mechanic.userId(), 0), "status", "DRAFT");
        api.put("/service-records/" + work)
                .as(owner)
                .json(with(change, "version", 5))
                .send()
                .expectError(409, "STALE_VERSION");
        api.put("/service-records/" + work)
                .as(owner)
                .json(with(change, "description", ""))
                .send()
                .expect(400);

        assertMessagesAfterOneMoreJob(1);
    }

    /** The query looks at the session itself and does not rely on the trigger. */
    @Test
    void sendsNothingToASessionThatIsOver() {
        jdbc.sql("ALTER TABLE user_sessions DISABLE TRIGGER tr_user_sessions_forget_push_device")
                .update();
        try {
            api.post("/auth/mobile/logout")
                    .json(refresh(phone.refreshToken()))
                    .send()
                    .expect(204);
        } finally {
            jdbc.sql("ALTER TABLE user_sessions ENABLE TRIGGER tr_user_sessions_forget_push_device")
                    .update();
        }
        assertThat(rowsOf(address)).isOne();

        assertMessagesAfterOneMoreJob(0);
    }

    /** A session ends after 14 days without use, and after 90 in any case. */
    @ParameterizedTest
    @ValueSource(ints = {14, 90})
    void sendsNothingOnceASessionIsTooOld(int days) {
        clock.advance(Duration.ofDays(days));
        owner = shops.signIn(owner.email(), owner.password());

        assertMessagesAfterOneMoreJob(0);
    }

    /** Without the first having signed out. The second works in another shop. */
    @Test
    void movesAPhoneToWhoeverSignedInLast() {
        Session otherOwner = shops.registerOwner();
        Session second = shops.signInOnMobile(otherOwner.email(), otherOwner.password());

        register(second, "ANDROID", address);

        assertThat(jdbc.sql("SELECT user_id FROM push_devices WHERE token = ?")
                        .param(address)
                        .query(UUID.class)
                        .list())
                .containsExactly(second.userId());
        assertMessagesAfterOneMoreJob(0);
    }

    /** Of two phones of one person only the one that asks. It stays signed in, and may want notifications again. */
    @Test
    void forgetsAPhoneThatWantsNoMoreNotifications() {
        Session tablet = shops.signInOnMobile(mechanic.email(), mechanic.password());
        String tabletAddress = newAddress();
        register(tablet, "IOS", tabletAddress);

        forget(phone).expect(204);

        assertThat(rowsOf(address)).isZero();
        assertThat(rowsOf(tabletAddress)).isOne();
        assertMessagesAfterOneMoreJob(0);
        await().untilAsserted(() -> assertThat(server.messagesTo(tabletAddress)).hasSize(1));
        forget(phone).expect(204);

        register(phone, "ANDROID", address);

        assertMessagesAfterOneMoreJob(1);
    }

    @Test
    void refusesToForgetAPhoneForASessionThatHasEnded() {
        api.post("/auth/mobile/logout")
                .json(refresh(phone.refreshToken()))
                .send()
                .expect(204);

        forget(phone).expectError(401, "UNAUTHENTICATED");
    }

    /**
     * The session is deleted and not only ended, so there is nothing any more that the phone could belong to. If its
     * address is still with an older session of the same person, both requests want that row too.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void refusesAPhoneWhoseAccountIsDeletedAtTheSameMoment(boolean registeredBefore) {
        Session newPhone = shops.signInOnMobile(mechanic.email(), mechanic.password());
        UUID session = jdbc.sql("""
                        SELECT id FROM user_sessions s WHERE user_id = ? AND client = 'MOBILE'
                           AND NOT EXISTS (SELECT FROM push_devices WHERE session_id = s.id)""").param(mechanic.userId()).query(UUID.class).single();

        List<ApiResponse> answers = queue.at(
                "user_sessions",
                session,
                List.of(
                        () -> api.post("/users/me/deletion")
                                .as(mechanic)
                                .json(accountDeletion(mechanic.password()))
                                .send(),
                        () -> api.put("/users/me/push-device")
                                .as(newPhone)
                                .json(pushDevice("ANDROID", registeredBefore ? address : newAddress()))
                                .send()));

        answers.getFirst().expect(204);
        answers.getLast().expectError(401, "UNAUTHENTICATED");
    }

    @Test
    void refusesAPhoneThatSignsOutAtTheSameMoment() {
        String lateAddress = newAddress();
        UUID session = jdbc.sql("SELECT session_id FROM push_devices WHERE token = ?")
                .param(address)
                .query(UUID.class)
                .single();

        List<ApiResponse> answers = queue.at(
                "user_sessions",
                session,
                List.of(
                        () -> api.post("/auth/mobile/logout")
                                .json(refresh(phone.refreshToken()))
                                .send(),
                        () -> api.put("/users/me/push-device")
                                .as(phone)
                                .json(pushDevice("ANDROID", lateAddress))
                                .send()));

        answers.getFirst().expect(204);
        answers.getLast().expectError(401, "UNAUTHENTICATED");
        assertThat(rowsOf(address) + rowsOf(lateAddress)).isZero();
    }

    @Test
    void movesAPhoneOnceHoweverManySessionsAskAtTheSameMoment() {
        List<Session> sessions = List.of(phone, mechanic, owner, shops.registerOwner());

        List<Supplier<ApiResponse>> requests = sessions.stream()
                .map(session -> api.put("/users/me/push-device").as(session).json(pushDevice("IOS", address)))
                .<Supplier<ApiResponse>>map(call -> call::send)
                .toList();
        Race.between(requests).forEach(answer -> answer.expect(204));

        assertThat(rowsOf(address)).isOne();
    }

    @Test
    void forgetsAPhoneThatHasGone() {
        server.answer(404, "{\"error\": {\"details\": [{\"errorCode\": \"UNREGISTERED\"}]}}");

        addWork(owner, mechanic, "DRAFT");

        await().untilAsserted(() -> assertThat(rowsOf(address)).isZero());
    }

    @Test
    void savesTheWorkWhateverGoogleSays() {
        server.answer(503, "");

        UUID work = addWork(owner, mechanic, "DRAFT");

        await().untilAsserted(() -> assertThat(server.messagesTo(address)).hasSize(1));
        api.get("/service-records/" + work).as(mechanic).send().expect(200);
        assertThat(rowsOf(address)).isOne();
    }

    /**
     * Gives the mechanic one more job, and then some to a colleague. Messages go out in the order of the jobs, so by the
     * time the colleague has all of theirs, one to the mechanic would be on its way.
     *
     * @param all how many messages the phone of the mechanic has got by then
     */
    private void assertMessagesAfterOneMoreJob(int all) {
        Session colleague = shops.addColleague(owner, "MECHANIC");
        String witness = newAddress();
        register(shops.signInOnMobile(colleague.email(), colleague.password()), "ANDROID", witness);
        addWork(owner, mechanic, "DRAFT");
        for (int i = 0; i < 4; i++) {
            addWork(owner, colleague, "DRAFT");
        }
        await().untilAsserted(() -> assertThat(server.messagesTo(witness)).hasSize(4));
        await().untilAsserted(() -> assertThat(server.messagesTo(address)).hasSize(all));
    }

    private ApiResponse forget(Session session) {
        return api.delete("/users/me/push-device").as(session).send();
    }

    private void register(Session session, String platform, String deviceToken) {
        api.put("/users/me/push-device")
                .as(session)
                .json(pushDevice(platform, deviceToken))
                .send()
                .expect(204);
    }

    private UUID addWork(Session caller, Session worker, String status) {
        return api.post("/service-records")
                .as(caller)
                .json(with(newWork(car, worker.userId()), "status", status))
                .send()
                .expect(201)
                .id();
    }

    private long rowsOf(String deviceToken) {
        return jdbc.sql("SELECT count(*) FROM push_devices WHERE token = ?")
                .param(deviceToken)
                .query(Long.class)
                .single();
    }

    private static String newAddress() {
        return "phone-" + UUID.randomUUID();
    }
}
