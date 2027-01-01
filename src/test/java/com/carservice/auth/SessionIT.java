package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the database keeps of a session, and what happens when two requests meet at one. All through the phone's
 * endpoints, because {@link AuthIT} takes the web's.
 */
@IntegrationTest
class SessionIT {

    private static final String NEW_PASSWORD = "alta-cheie-dinamometrica";

    @LocalServerPort
    private int port;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private RowQueue queue;

    @Autowired
    private ShopRows rows;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private Session mechanic;
    private Session phone;

    @BeforeEach
    void signInOnThePhone() {
        owner = shops.registerOwner();
        mechanic = shops.addColleague(owner, "MECHANIC");
        phone = shops.signInOnMobile(mechanic.email(), mechanic.password());
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** The answer was lost in a cellar, and the phone stayed there. */
    @Test
    void renewsWithAUsedTokenAfterTenDaysIfItsSuccessorWasNeverUsed() {
        ApiResponse lost = refresh(phone.refreshToken()).expect(200);
        clock.advance(Duration.ofDays(10));

        ApiResponse renewed = refresh(phone.refreshToken()).expect(200);

        assertGivesAccess(renewed);
        refresh(tokenIn(renewed)).expect(200);
        // Whoever still has the lost one, a thief or the phone, ends it for both.
        refresh(tokenIn(lost)).expectError(401, "SESSION_ENDED");
        assertThat(openPhoneSessions()).isEmpty();
        assertNoAccess(renewed);
    }

    /** Every answer gets lost, for longer than one token lives. Each new one counts for two weeks again. */
    @Test
    void renewsAsOftenAsTheAnswerIsLost() {
        List<String> lost = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            lost.add(tokenIn(refresh(phone.refreshToken()).expect(200)));
            clock.advance(Duration.ofDays(6));
        }

        ApiResponse arrived = refresh(phone.refreshToken()).expect(200);

        assertGivesAccess(arrived);
        assertThat(openPhoneSessions()).hasSize(1);
        refresh(lost.getFirst()).expectError(401, "SESSION_ENDED");
        refresh(tokenIn(arrived)).expectError(401, "SESSION_ENDED");
    }

    /** Whatever the client says that it is, the longer time belongs to sessions that began on a phone. */
    @Test
    void givesABrowserNoMoreTimeForCallingItselfAnApp() {
        api.post("/auth/refresh")
                .csrf()
                .cookie("refresh_token", owner.refreshToken())
                .header("X-Client-Version", "ios/1.0.0")
                .send()
                .expect(200);
        clock.advance(Duration.ofSeconds(31));

        refresh(owner.refreshToken()).expectError(401, "SESSION_ENDED");
        api.post("/auth/refresh")
                .csrf()
                .cookie("refresh_token", owner.refreshToken())
                .header("X-Client-Version", "ios/1.0.0")
                .send()
                .expectError(401, "SESSION_ENDED");

        assertThat(jdbc.sql("SELECT count(*) FROM user_sessions WHERE user_id = ? AND revoked_at IS NULL")
                        .param(owner.userId())
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void endsTheSessionForGoodWhenAUsedTokenComesBackAfterItsSuccessor() {
        ApiResponse second = refresh(phone.refreshToken()).expect(200);
        clock.advance(Duration.ofDays(1));
        ApiResponse third = refresh(tokenIn(second)).expect(200);
        clock.advance(Duration.ofDays(9));

        refresh(phone.refreshToken()).expectError(401, "SESSION_ENDED");

        assertThat(openPhoneSessions()).isEmpty();
        refresh(tokenIn(third)).expectError(401, "SESSION_ENDED");
        assertNoAccess(third);
    }

    /** A copy of a used token must not be good for longer than the session of a phone that lies in a drawer. */
    @Test
    void doesNotWakeASessionThatNobodyHasUsedForTwoWeeks() {
        refresh(phone.refreshToken()).expect(200);
        clock.advance(Duration.ofDays(14));

        refresh(phone.refreshToken()).expectError(401, "SESSION_ENDED");
    }

    @Test
    void endsTheSessionWhenATokenFromTwoRefreshesAgoComesBackAtOnce() {
        ApiResponse second = refresh(phone.refreshToken()).expect(200);
        ApiResponse third = refresh(tokenIn(second)).expect(200);

        refresh(phone.refreshToken()).expectError(401, "SESSION_ENDED");

        assertThat(openPhoneSessions()).isEmpty();
        assertNoAccess(third);
    }

    @Test
    void leavesOnlyTheLastOfManyRefreshesUsable() {
        List<ApiResponse> answers = atTheSession(
                Collections.nCopies(6, () -> refresh(phone.refreshToken()).expect(200)));

        assertThat(answers).extracting(SessionIT::tokenIn).doesNotHaveDuplicates();
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM refresh_tokens
                        WHERE session_id = ? AND used_at IS NULL AND retired_at IS NULL""").param(phoneSession()).query(Long.class).single())
                .isEqualTo(1);
        refresh(tokenIn(answers.getLast())).expect(200);
        refresh(tokenIn(answers.getFirst())).expectError(401, "SESSION_ENDED");
    }

    /** The last guard, should the application ever forget to lock. */
    @Test
    void cannotStoreASecondCurrentTokenForASession() {
        assertThatExceptionOfType(DuplicateKeyException.class)
                .isThrownBy(() -> jdbc.sql("""
                        INSERT INTO refresh_tokens (id, shop_id, session_id, token_hash, created_at, expires_at)
                        SELECT gen_random_uuid(), shop_id, session_id, 'another', created_at, expires_at
                        FROM refresh_tokens WHERE session_id = ?""").param(phoneSession()).update());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void staysSignedOutWhenARefreshMeetsTheSignOut(boolean refreshFirst) {
        Supplier<ApiResponse> refresh = () -> refresh(phone.refreshToken());
        Supplier<ApiResponse> signOut = () -> signOut().expect(204);

        List<ApiResponse> answers = atTheSession(refreshFirst ? List.of(refresh, signOut) : List.of(signOut, refresh));

        assertThat(openPhoneSessions()).isEmpty();
        if (refreshFirst) {
            assertNoAccess(answers.getFirst().expect(200));
        } else {
            answers.getLast().expectError(401, "SESSION_ENDED");
        }
        signOut().expect(204);
    }

    /** The password is checked before the row is locked, so both orders have to end without a way in. */
    @ParameterizedTest
    @CsvSource({
        "a new password, 401, INVALID_CREDENTIALS",
        "deactivation,   403, ACCOUNT_DISABLED",
        "removal,        401, INVALID_CREDENTIALS"
    })
    void leavesNoSessionWhenSomeoneSignsInWhileTheirAccessEnds(String end, int status, String code) {
        Supplier<ApiResponse> signIn = () -> api.post("/auth/mobile/login")
                .json(Bodies.signIn(mechanic.email(), mechanic.password()))
                .send();
        Supplier<ApiResponse> loseAccess = () -> endAccess(end);

        List<ApiResponse> tooLate = queue.at("users", mechanic.userId(), List.of(loseAccess, signIn));

        tooLate.getLast().expectError(status, code);
        assertThat(openPhoneSessions()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"a new password", "deactivation", "removal"})
    void endsTheSessionOfSomeoneWhoSignedInJustBeforeTheirAccessEnded(String end) {
        Supplier<ApiResponse> signIn = () -> api.post("/auth/mobile/login")
                .json(Bodies.signIn(mechanic.email(), mechanic.password()))
                .send();
        Supplier<ApiResponse> loseAccess = () -> endAccess(end);

        List<ApiResponse> inTime = queue.at("users", mechanic.userId(), List.of(signIn, loseAccess));

        assertThat(openPhoneSessions()).isEmpty();
        assertNoAccess(inTime.getFirst().expect(200));
    }

    /** A slow or patient sender must not get more time than anyone else: the rest of the body comes too late. */
    @Test
    void refusesARequestWhoseSenderLosesAccessWhileItIsArriving() throws Exception {
        String body = new JsonMapper().writeValueAsString(Bodies.newVehicle());
        String head = "POST /api/v1/vehicles HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
                + "Content-Type: application/json\r\nContent-Length: " + body.length() + "\r\n"
                + "Authorization: Bearer " + mechanic.accessToken() + "\r\n\r\n";
        try (var socket = new Socket("localhost", port)) {
            socket.setSoTimeout(10_000);
            send(socket, head + body.substring(0, body.length() / 2));
            // As far as the server gets with half a body. There is no sign of it from outside.
            Thread.sleep(500);
            endAccess("deactivation");
            List<String> before = rows.of(owner.shopId());

            send(socket, body.substring(body.length() / 2));
            String answer = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            assertThat(answer).startsWith("HTTP/1.1 401").contains("\"code\":\"UNAUTHENTICATED\"");
            assertThat(rows.of(owner.shopId())).isEqualTo(before);
        }
    }

    private static void send(Socket socket, String text) throws IOException {
        socket.getOutputStream().write(text.getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }

    @Test
    void changesNothingWhenTheShopIsSuspended() {
        setStatusOfShop("SUSPENDED");
        List<String> before = rows.of(owner.shopId());

        refresh(phone.refreshToken()).expectError(401, "SESSION_ENDED");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        setStatusOfShop("ACTIVE");
        refresh(phone.refreshToken()).expect(200);
    }

    private ApiResponse endAccess(String how) {
        return switch (how) {
            case "a new password" ->
                api.put("/users/me/password")
                        .as(mechanic)
                        .json(Bodies.passwordChange(mechanic.password(), NEW_PASSWORD))
                        .send()
                        .expect(204);
            case "deactivation" ->
                api.put("/users/" + mechanic.userId())
                        .as(owner)
                        .json(Bodies.with(Bodies.colleagueChange(0), "active", false))
                        .send()
                        .expect(200);
            case "removal" ->
                api.delete("/users/" + mechanic.userId()).as(owner).send().expect(204);
            default -> throw new IllegalArgumentException(how);
        };
    }

    private List<ApiResponse> atTheSession(List<Supplier<ApiResponse>> requests) {
        return queue.at("user_sessions", phoneSession(), requests);
    }

    private UUID phoneSession() {
        return openPhoneSessions().getFirst();
    }

    private List<UUID> openPhoneSessions() {
        return jdbc.sql("SELECT id FROM user_sessions WHERE user_id = ? AND client = 'MOBILE' AND revoked_at IS NULL")
                .param(mechanic.userId())
                .query(UUID.class)
                .list();
    }

    private void setStatusOfShop(String status) {
        jdbc.sql("UPDATE shops SET status = ? WHERE id = ?")
                .params(status, owner.shopId())
                .update();
    }

    private ApiResponse refresh(String token) {
        return api.post("/auth/mobile/refresh").json(Bodies.refresh(token)).send();
    }

    private ApiResponse signOut() {
        return api.post("/auth/mobile/logout")
                .json(Bodies.refresh(phone.refreshToken()))
                .send();
    }

    private void assertGivesAccess(ApiResponse signedIn) {
        askWith(signedIn).expect(200);
    }

    private void assertNoAccess(ApiResponse signedIn) {
        askWith(signedIn).expectError(401, "UNAUTHENTICATED");
    }

    private ApiResponse askWith(ApiResponse signedIn) {
        return api.get("/shop")
                .header(
                        "Authorization",
                        "Bearer " + signedIn.json().get("accessToken").stringValue())
                .send();
    }

    private static String tokenIn(ApiResponse answer) {
        return answer.json().get("refreshToken").stringValue();
    }
}
