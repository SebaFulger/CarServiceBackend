package com.carservice.auth;

import static com.carservice.support.Bodies.newEmail;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.LeakedPasswordService;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class AuthIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void registersAShopAndSignsItsOwnerInOnTheWeb() {
        String email = newEmail();
        JsonNode registration =
                register(email.toUpperCase(), "cheie-dinamometrica").expect(201).json();

        ApiResponse signedIn = login(email, "cheie-dinamometrica").expect(200);

        JsonNode body = signedIn.json();
        assertThat(body.propertyNames())
                .containsExactlyInAnyOrder("sessionId", "accessToken", "expiresInSeconds", "user");
        assertThat(body.get("expiresInSeconds").intValue()).isEqualTo(900);
        assertThat(body.get("user").toString()).isEqualTo("""
                        {"id":"%s","fullName":"Ștefan Moldovan","email":"%s","role":"OWNER",\
                        "shop":{"id":"%s","name":"Atelier Nord","currency":"RON","timeZone":"Europe/Bucharest"}}""".formatted(
                        registration.get("userId").stringValue(),
                        email,
                        registration.get("shopId").stringValue()));
        assertThat(signedIn.setCookie("refresh_token").orElseThrow())
                .contains("Path=/api/v1/auth", "Max-Age=1209600", "Secure", "HttpOnly", "SameSite=Strict");
    }

    @Test
    void knowsTheDemoAccountsOnlyInTheLocalProfile() {
        login("owner@nord.test", "cheie-dinamometrica").expectError(401, "INVALID_CREDENTIALS");
    }

    @Test
    void refusesAnEmailThatHasAnAccountInAnyShop() {
        Session owner = shops.registerOwner();

        register(owner.email().toUpperCase(), "alta-parola-lunga").expectError(409, "EMAIL_TAKEN", "email TAKEN");
    }

    @Test
    void refusesALeakedPassword() {
        register(newEmail(), LeakedPasswordService.LEAKED)
                .expectError(400, "VALIDATION_FAILED", "password BREACHED_PASSWORD");
    }

    @Test
    void givesTheSameAnswerForAnUnknownEmailAndAWrongPassword() {
        Session owner = shops.registerOwner();

        ApiResponse wrongPassword = login(owner.email(), "gresit").expectError(401, "INVALID_CREDENTIALS");
        ApiResponse unknownEmail = login(newEmail(), "gresit").expectError(401, "INVALID_CREDENTIALS");

        assertThat(unknownEmail.json().get("message"))
                .isEqualTo(wrongPassword.json().get("message"));
        assertThat(unknownEmail.headers().map().keySet())
                .isEqualTo(wrongPassword.headers().map().keySet());
    }

    @Test
    void locksAnEmailAfterFiveWrongPasswordsForFifteenMinutes() {
        Session owner = shops.registerOwner();
        for (int attempt = 1; attempt <= 5; attempt++) {
            login(owner.email(), "gresit").expectError(401, "INVALID_CREDENTIALS");
        }

        ApiResponse locked = login(owner.email(), owner.password()).expectError(429, "TOO_MANY_ATTEMPTS");
        assertThat(Integer.parseInt(locked.header("Retry-After"))).isBetween(890, 900);

        clock.advance(Duration.ofMinutes(15));
        login(owner.email(), owner.password()).expect(200);
    }

    @Test
    void forgetsWrongPasswordsAfterTheRightOne() {
        Session owner = shops.registerOwner();
        for (int round = 1; round <= 2; round++) {
            for (int attempt = 1; attempt <= 4; attempt++) {
                login(owner.email(), "gresit").expectError(401, "INVALID_CREDENTIALS");
            }
            login(owner.email(), owner.password()).expect(200);
        }
    }

    @Test
    void refusesAnAccessTokenAfterFifteenMinutesAndRefreshes() {
        Session owner = shops.registerOwner();
        clock.advance(Duration.ofMinutes(15).plusSeconds(1));

        changePassword(owner, "gresit", "o-parola-noua-lunga").expectError(401, "UNAUTHENTICATED");
        String renewed = refresh(owner.refreshToken())
                .expect(200)
                .json()
                .get("accessToken")
                .stringValue();

        assertGivesAccess(renewed);
    }

    @Test
    void refreshesAgainWithTheSameTokenWhenTheFirstAnswerWasLost() {
        Session owner = shops.registerOwner();
        String lost = refresh(owner.refreshToken()).expect(200).cookie("refresh_token");
        clock.advance(Duration.ofSeconds(25));

        ApiResponse second = refresh(owner.refreshToken()).expect(200);

        assertThat(second.cookie("refresh_token")).isNotIn(owner.refreshToken(), lost);
        refresh(second.cookie("refresh_token")).expect(200);
    }

    @Test
    void endsTheSessionWhenAnOldTokenComesBackLater() {
        Session owner = shops.registerOwner();
        ApiResponse renewed = refresh(owner.refreshToken()).expect(200);
        clock.advance(Duration.ofSeconds(31));

        refresh(owner.refreshToken()).expectError(401, "SESSION_ENDED");

        refresh(renewed.cookie("refresh_token")).expectError(401, "SESSION_ENDED");
        assertGivesNoAccess(renewed.json().get("accessToken").stringValue());
    }

    @Test
    void endsTheSessionWhenAReplacedTokenIsUsed() {
        Session owner = shops.registerOwner();
        String stolen = refresh(owner.refreshToken()).expect(200).cookie("refresh_token");
        String current = refresh(owner.refreshToken()).expect(200).cookie("refresh_token");

        refresh(stolen).expectError(401, "SESSION_ENDED");

        refresh(current).expectError(401, "SESSION_ENDED");
    }

    @Test
    void leavesOneUsableTokenAfterParallelRefreshes() {
        Session owner = shops.registerOwner();

        List<ApiResponse> answers = Race.of(8, () -> refresh(owner.refreshToken()));

        assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).isEqualTo(200));
        List<Integer> second = answers.stream()
                .map(answer -> refresh(answer.cookie("refresh_token")).status())
                .toList();
        assertThat(second).filteredOn(status -> status == 200).hasSizeLessThanOrEqualTo(1);
    }

    @Test
    void endsASessionAfterFourteenDaysWithoutUse() {
        Session owner = shops.registerOwner();
        clock.advance(Duration.ofDays(14));

        refresh(owner.refreshToken()).expectError(401, "SESSION_ENDED");
    }

    @Test
    void endsASessionAfterNinetyDaysHoweverMuchItIsUsed() {
        String token = shops.registerOwner().refreshToken();
        for (int day = 0; day < 80; day += 10) {
            clock.advance(Duration.ofDays(10));
            token = refresh(token).expect(200).cookie("refresh_token");
        }
        ApiResponse last = refresh(token).expect(200);
        assertThat(last.setCookie("refresh_token").orElseThrow()).containsPattern("Max-Age=8(64000|63999)");

        clock.advance(Duration.ofDays(10));
        refresh(last.cookie("refresh_token")).expectError(401, "SESSION_ENDED");
    }

    @Test
    void asksForTheCsrfHeaderWhereTheBrowserSendsTheCookieByItself() {
        Session owner = shops.registerOwner();

        api.post("/auth/refresh")
                .cookie("refresh_token", owner.refreshToken())
                .cookie("XSRF-TOKEN", ApiClient.CSRF_TOKEN)
                .send()
                .expectError(403, "CSRF_FAILED");
        api.post("/auth/refresh?_csrf=" + ApiClient.CSRF_TOKEN)
                .cookie("refresh_token", owner.refreshToken())
                .cookie("XSRF-TOKEN", ApiClient.CSRF_TOKEN)
                .send()
                .expectError(403, "CSRF_FAILED");
        api.post("/auth/logout")
                .cookie("refresh_token", owner.refreshToken())
                .cookie("XSRF-TOKEN", ApiClient.CSRF_TOKEN)
                .header("X-XSRF-TOKEN", UUID.randomUUID().toString())
                .as(owner)
                .send()
                .expectError(403, "CSRF_FAILED");

        assertGivesAccess(owner.accessToken());
    }

    @Test
    void issuesACsrfTokenThatScriptsCanRead() {
        ApiResponse response = api.get("/auth/csrf").send().expect(204);

        assertThat(response.setCookie("XSRF-TOKEN").orElseThrow())
                .contains("Path=/;", "Secure", "SameSite=Strict")
                .doesNotContain("HttpOnly");
    }

    @Test
    void ignoresAStaleAccessTokenOnPublicEndpoints() {
        Session owner = shops.registerOwner();

        api.post("/auth/login")
                .header("Authorization", "Bearer stale")
                .json(Map.of("email", owner.email(), "password", owner.password()))
                .send()
                .expect(200);
        refreshCall(owner.refreshToken())
                .header("Authorization", "Bearer stale")
                .send()
                .expect(200);
    }

    @Test
    void signsOutWithAnyTokenOfTheSession() {
        Session owner = shops.registerOwner();
        ApiResponse renewed = refresh(owner.refreshToken()).expect(200);

        ApiResponse signedOut = logout(owner.refreshToken()).expect(204);

        assertThat(signedOut.setCookie("refresh_token").orElseThrow())
                .startsWith("refresh_token=;")
                .contains("Path=/api/v1/auth", "Max-Age=0");
        refresh(renewed.cookie("refresh_token")).expectError(401, "SESSION_ENDED");
        assertGivesNoAccess(owner.accessToken());
        logout("not-a-token").expect(204);
    }

    /** Ana's sign-out was waiting while Vlad signed in from another tab, so it carries his cookie. */
    @Test
    void leavesTheSessionAndTheCookieOfSomeoneElseAlone() {
        Session ana = shops.registerOwner();
        ApiResponse vlad = login(ana.email(), ana.password()).expect(200);
        String vladsCookie = vlad.cookie("refresh_token");
        String anasSession = sessionOf(refresh(ana.refreshToken()).expect(200));

        ApiResponse late = logout(vladsCookie, anasSession).expect(204);

        assertThat(late.setCookie("refresh_token")).isEmpty();
        assertGivesAccess(ana.accessToken());
        ApiResponse renewed = refresh(vladsCookie).expect(200);
        assertThat(sessionOf(renewed)).isEqualTo(sessionOf(vlad)).isNotEqualTo(anasSession);

        ApiResponse meant =
                logout(renewed.cookie("refresh_token"), sessionOf(vlad)).expect(204);
        assertThat(meant.setCookie("refresh_token").orElseThrow()).startsWith("refresh_token=;");
        refresh(renewed.cookie("refresh_token")).expectError(401, "SESSION_ENDED");
        assertGivesAccess(ana.accessToken());
    }

    @Test
    void clearsACookieThatBelongsToNoSession() {
        ApiResponse signedOut =
                logout("not-a-token", UUID.randomUUID().toString()).expect(204);

        assertThat(signedOut.setCookie("refresh_token").orElseThrow()).startsWith("refresh_token=;");
    }

    @Test
    void keepsPhoneSessionsApartFromTheWeb() {
        Session web = shops.registerOwner();
        ApiResponse phone = api.post("/auth/mobile/login")
                .json(Map.of("email", web.email(), "password", web.password()))
                .send()
                .expect(200);
        String phoneToken = phone.json().get("refreshToken").stringValue();
        assertThat(phone.headers().allValues("Set-Cookie")).isEmpty();

        refresh(phoneToken).expectError(401, "SESSION_ENDED");
        mobileRefresh(web.refreshToken()).expectError(401, "SESSION_ENDED");
        logout(phoneToken).expect(204);

        String next =
                mobileRefresh(phoneToken).expect(200).json().get("refreshToken").stringValue();
        api.post("/auth/mobile/logout")
                .json(Map.of("refreshToken", next))
                .send()
                .expect(204);
        mobileRefresh(next).expectError(401, "SESSION_ENDED");
        refresh(web.refreshToken()).expect(200);
    }

    @Test
    void endsTheOtherSessionsWhenThePasswordChanges() {
        Session here = shops.registerOwner();
        Session elsewhere = shops.signIn(here.email(), here.password());

        changePassword(here, here.password(), "alta-cheie-dinamometrica").expect(204);

        assertGivesAccess(here.accessToken());
        assertGivesNoAccess(elsewhere.accessToken());
        refresh(elsewhere.refreshToken()).expectError(401, "SESSION_ENDED");
        login(here.email(), here.password()).expectError(401, "INVALID_CREDENTIALS");
        login(here.email(), "alta-cheie-dinamometrica").expect(200);
    }

    @Test
    void countsWrongCurrentPasswordsTowardsTheSameLock() {
        Session owner = shops.registerOwner();
        for (int attempt = 1; attempt <= 5; attempt++) {
            changePassword(owner, "gresit", "alta-cheie-dinamometrica")
                    .expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");
        }

        changePassword(owner, owner.password(), "alta-cheie-dinamometrica").expectError(429, "TOO_MANY_ATTEMPTS");
        login(owner.email(), owner.password()).expectError(429, "TOO_MANY_ATTEMPTS");
    }

    @Test
    void refusesALeakedNewPassword() {
        Session owner = shops.registerOwner();

        changePassword(owner, owner.password(), LeakedPasswordService.LEAKED)
                .expectError(400, "VALIDATION_FAILED", "newPassword BREACHED_PASSWORD");
    }

    @Test
    void namesEveryWrongFieldOfARegistration() {
        api.post("/auth/register")
                .json(Map.of("shopName", " ", "fullName", "x".repeat(121), "email", "ana", "password", "scurta"))
                .send()
                .expectError(
                        400,
                        "VALIDATION_FAILED",
                        "email INVALID_FORMAT",
                        "fullName TOO_LONG",
                        "password TOO_SHORT",
                        "shopName REQUIRED");
    }

    private ApiResponse register(String email, String password) {
        return api.post("/auth/register")
                .json(Map.of(
                        "shopName",
                        " Atelier Nord ",
                        "fullName",
                        "Ștefan Moldovan",
                        "email",
                        email,
                        "password",
                        password))
                .send();
    }

    private ApiResponse login(String email, String password) {
        return api.post("/auth/login")
                .json(Map.of("email", email, "password", password))
                .send();
    }

    private ApiResponse refresh(String token) {
        return refreshCall(token).send();
    }

    private ApiClient.Call refreshCall(String token) {
        return api.post("/auth/refresh").cookie("refresh_token", token).csrf();
    }

    private ApiResponse mobileRefresh(String token) {
        return api.post("/auth/mobile/refresh")
                .json(Map.of("refreshToken", token))
                .send();
    }

    private ApiResponse logout(String token) {
        return api.post("/auth/logout").cookie("refresh_token", token).csrf().send();
    }

    private ApiResponse logout(String token, String sessionId) {
        return api.post("/auth/logout?sessionId=" + sessionId)
                .cookie("refresh_token", token)
                .csrf()
                .send();
    }

    private static String sessionOf(ApiResponse signedIn) {
        return signedIn.json().get("sessionId").stringValue();
    }

    private ApiResponse changePassword(Session session, String current, String next) {
        return api.put("/users/me/password")
                .as(session)
                .json(Map.of("currentPassword", current, "newPassword", next))
                .send();
    }

    /** An unknown path is a 404 for someone who is signed in, and a 401 for everyone else. */
    private void assertGivesAccess(String accessToken) {
        api.get("/nothing-here")
                .header("Authorization", "Bearer " + accessToken)
                .send()
                .expectError(404, "NOT_FOUND");
    }

    private void assertGivesNoAccess(String accessToken) {
        api.get("/nothing-here")
                .header("Authorization", "Bearer " + accessToken)
                .send()
                .expectError(401, "UNAUTHENTICATED");
    }
}
