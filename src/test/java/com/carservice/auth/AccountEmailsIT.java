package com.carservice.auth;

import static com.carservice.support.Bodies.acceptance;
import static com.carservice.support.Bodies.emailChange;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.newShop;
import static com.carservice.support.Bodies.passwordChange;
import static com.carservice.support.Bodies.passwordReset;
import static com.carservice.support.Bodies.registration;
import static com.carservice.support.Bodies.signIn;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.LeakedPasswordService;
import com.carservice.support.MailServer.Mail;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** Registration, a forgotten password and a new address, from the question to the click in the email. */
@IntegrationTest
class AccountEmailsIT {

    private static final String NEW_PASSWORD = "alta-cheie-dinamometrica";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void createsTheShopOnlyWhenTheAddressIsConfirmed() {
        String email = newEmail();
        askForShop(with(registration(email), "language", "EN"));

        Mail mail = mailbox.next(email);

        assertThat(mail.from()).isEqualTo("CarService <no-reply@carservice.test>");
        assertThat(mail.contentType()).startsWith("text/plain");
        assertThat(mail.subject()).isEqualTo("Confirm your address for CarService");
        assertThat(mail.text()).containsPattern("\nhttps://carservice\\.test/confirm-registration#[A-Za-z0-9_-]{64}\n");
        String token = mail.text().replaceAll("(?s).*#(\\S+).*", "$1");
        assertThat(lookUpRegistration(token).expect(200).text()).isEqualTo("{\"email\":\"%s\"}".formatted(email));
        login(email, TestShops.PASSWORD).expectError(401, "INVALID_CREDENTIALS");
        confirmRegistration(token).expect(204);
        JsonNode user = login(email, TestShops.PASSWORD).expect(200).json().get("user");
        assertThat(user.get("fullName").stringValue()).isEqualTo("Ștefan Moldovan");
        assertThat(user.get("shop").get("name").stringValue()).isEqualTo("Atelier Nord");
        // The language of the email is one choice, and that of the shop another.
        assertThat(user.get("shop").get("language").stringValue()).isEqualTo("RO");
        lookUpRegistration(token).expectError(404, "LINK_NOT_VALID");
        confirmRegistration(token).expectError(404, "LINK_NOT_VALID");
    }

    /**
     * Whoever registers an address of someone else must not get into the account, in whatever order the two ask. The
     * stranger sends all that an older web app sent. Ana uses each of the links in turn, hers or his.
     */
    @ParameterizedTest
    @CsvSource({"0, 1, 0", "0, 1, 1", "1, 0, 0", "1, 0, 1", "1, 1, 0", "1, 1, 1", "1, 1, 2", "0, 2, 2", "2, 0, 0"})
    void letsNobodyIntoAnAccountWhoCannotReadItsMail(int strangerBefore, int strangerAfter, int used) {
        String email = newEmail();
        String chosenByTheStranger = "parola-strainului-42";
        Map<String, Object> ofTheStranger = registration(email);
        ofTheStranger.putAll(
                Map.of("shopName", "Altceva SRL", "fullName", "Un Străin", "password", chosenByTheStranger));
        for (int i = 0; i < strangerBefore; i++) {
            askForShop(ofTheStranger);
        }
        askForShop(registration(email));
        for (int i = 0; i < strangerAfter; i++) {
            askForShop(ofTheStranger);
        }

        List<String> tokens = Stream.generate(() -> mailbox.nextToken(email))
                .limit(strangerBefore + 1 + strangerAfter)
                .toList();
        assertThat(tokens)
                .allSatisfy(token -> assertThat(
                                lookUpRegistration(token).expect(200).text())
                        .isEqualTo("{\"email\":\"%s\"}".formatted(email)));
        confirmRegistration(tokens.get(used)).expect(204);

        login(email, chosenByTheStranger).expectError(401, "INVALID_CREDENTIALS");
        assertThat(login(email, TestShops.PASSWORD)
                        .expect(200)
                        .json()
                        .get("user")
                        .get("shop")
                        .get("name")
                        .stringValue())
                .isEqualTo("Atelier Nord");
        assertThat(tokens).allSatisfy(token -> {
            lookUpRegistration(token).expectError(404, "LINK_NOT_VALID");
            confirmRegistration(token).expectError(404, "LINK_NOT_VALID");
        });
        // Ana has a password of her own. The stranger's was never stored, and neither was a name.
        assertThat(jdbc.sql("""
                                SELECT column_name FROM information_schema.columns
                                WHERE table_name = 'registrations'""").query(String.class).list())
                .containsExactlyInAnyOrder("id", "email", "language", "token_hash", "created_at", "expires_at");
    }

    @Test
    void endsARegistrationAfterTwoDays() {
        String inTime = shops.askForShop(newEmail());
        clock.advance(Duration.ofHours(1));
        String late = shops.askForShop(newEmail());
        clock.advance(Duration.ofHours(46).plusMinutes(59));
        confirmRegistration(inTime).expect(204);

        clock.advance(Duration.ofHours(1).plusMinutes(1));

        confirmRegistration(late).expectError(404, "LINK_NOT_VALID");
    }

    /** Everything that somebody could compare from outside, and the work that decides how long it takes. */
    @ParameterizedTest
    @ValueSource(strings = {"/auth/register", "/auth/password-reset"})
    void treatsAKnownAndAnUnknownAddressAlike(String question) {
        Session owner = shops.registerOwner();

        for (int time = 1; time <= 5; time++) {
            Map<String, Long> before = countRows();
            ApiResponse known = ask(question, owner.email());
            Map<String, Long> between = countRows();
            ApiResponse unknown = ask(question, "nobody-" + question.hashCode() + "@shop.test");

            assertThat(growth(before, between))
                    .isEqualTo(growth(between, countRows()))
                    .containsEntry("outgoing_emails", 1L)
                    .containsEntry("registrations", question.equals("/auth/register") ? 1L : 0L);
            assertThat(known.expect(202).text()).isEqualTo(unknown.expect(202).text());
            assertThat(headersOf(known)).isEqualTo(headersOf(unknown));
            mailbox.unopened(owner.email());
        }
    }

    @Test
    void tellsOnlyTheAddressItselfThatItHasAnAccount() {
        Session owner = shops.registerOwner();
        askForShop(registration(owner.email()));

        Mail mail = mailbox.next(owner.email());

        assertThat(mail.subject()).isEqualTo("Ai deja un cont CarService");
        assertThat(mail.text()).contains("https://carservice.test/sign-in").doesNotContain("#");
        login(owner.email(), owner.password()).expect(200);
    }

    @Test
    void doesNotCreateAShopForAnAddressThatGotAnAccountMeanwhile() {
        String email = newEmail();
        String registration = shops.askForShop(email);
        String invitation = shops.invite(shops.registerOwner(), email, "MECHANIC");
        api.post("/auth/invitations/accept").json(acceptance(invitation)).send().expect(204);
        long before = count("shops");

        lookUpRegistration(registration).expectError(404, "LINK_NOT_VALID");
        confirmRegistration(registration).expectError(404, "LINK_NOT_VALID");

        assertThat(count("shops")).isEqualTo(before);
    }

    @Test
    void setsANewPasswordAndSignsOutEverywhere() {
        Session owner = shops.registerOwner();
        Session phone = shops.signInOnMobile(owner.email(), owner.password());
        for (int guess = 0; guess < 5; guess++) {
            login(owner.email(), "gresit").expectError(401, "INVALID_CREDENTIALS");
        }
        login(owner.email(), owner.password()).expectError(429, "TOO_MANY_ATTEMPTS");

        String token = shops.askForNewPassword(owner.email());
        api.get("/shop").as(owner).send().expect(200);
        reset(token).expect(204);

        api.get("/shop").as(owner).send().expectError(401, "UNAUTHENTICATED");
        api.get("/shop").as(phone).send().expectError(401, "UNAUTHENTICATED");
        login(owner.email(), owner.password()).expectError(401, "INVALID_CREDENTIALS");
        login(owner.email(), NEW_PASSWORD).expect(200);
        reset(token).expectError(404, "LINK_NOT_VALID");
    }

    @Test
    void sendsNothingToAnAddressWithoutAnAccount() {
        String email = newEmail();
        ask("/auth/password-reset", email).expect(202);

        assertThat(mailbox.unopened(email)).isEmpty();
    }

    @Test
    void replacesAndEndsLinksForANewPassword() {
        Session owner = shops.registerOwner();
        String first = shops.askForNewPassword(owner.email());
        String second = shops.askForNewPassword(owner.email());
        reset(first).expectError(404, "LINK_NOT_VALID");

        clock.advance(Duration.ofHours(1));

        reset(second).expectError(404, "LINK_NOT_VALID");
        login(owner.email(), owner.password()).expect(200);
    }

    @Test
    void refusesALeakedPasswordAndKeepsTheLink() {
        String token = shops.askForNewPassword(shops.registerOwner().email());

        api.post("/auth/password-reset/confirm")
                .json(with(passwordReset(token), "newPassword", LeakedPasswordService.LEAKED))
                .send()
                .expectError(400, "VALIDATION_FAILED", "newPassword BREACHED_PASSWORD");
        reset(token).expect(204);
    }

    @Test
    void movesAnAccountToTheConfirmedAddressAndTellsTheOldOne() {
        Session owner = shops.registerOwner();
        String next = newEmail();
        String token = shops.askForNewEmail(owner, next);
        login(next, owner.password()).expectError(401, "INVALID_CREDENTIALS");

        api.post("/auth/email-change/confirm").json(link(token)).send().expect(204);

        assertThat(api.get("/users/me")
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("email")
                        .stringValue())
                .isEqualTo(next);
        login(next, owner.password()).expect(200);
        login(owner.email(), owner.password()).expectError(401, "INVALID_CREDENTIALS");
        Mail notice = mailbox.next(owner.email());
        assertThat(notice.subject()).isEqualTo("Adresa contului tău CarService s-a schimbat");
        assertThat(notice.text()).doesNotContain(next);
        api.post("/auth/email-change/confirm").json(link(token)).send().expectError(404, "LINK_NOT_VALID");
    }

    @Test
    void doesNotTellWhetherTheNewAddressHasAnAccount() {
        Session owner = shops.registerOwner();
        Session elsewhere = shops.registerOwner();

        ApiResponse taken =
                askForNewEmail(owner, elsewhere.email(), owner.password()).expect(202);
        ApiResponse free = askForNewEmail(owner, newEmail(), owner.password()).expect(202);

        assertThat(taken.text()).isEqualTo(free.text());
        assertThat(headersOf(taken)).isEqualTo(headersOf(free));
        Mail mail = mailbox.next(elsewhere.email());
        assertThat(mail.subject()).isEqualTo("Adresa are deja un cont CarService");
        assertThat(mail.text()).doesNotContain("#");
    }

    @Test
    void doesNotMoveAnAccountToAnAddressThatGotOneMeanwhile() {
        Session owner = shops.registerOwner();
        String next = newEmail();
        String token = shops.askForNewEmail(owner, next);
        shops.register(next, TestShops.PASSWORD);

        api.post("/auth/email-change/confirm").json(link(token)).send().expectError(404, "LINK_NOT_VALID");

        login(owner.email(), owner.password()).expect(200);
    }

    @Test
    void asksForThePasswordBeforeANewAddress() {
        Session owner = shops.registerOwner();
        for (int attempt = 0; attempt < 5; attempt++) {
            askForNewEmail(owner, newEmail(), "gresit")
                    .expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");
        }

        askForNewEmail(owner, newEmail(), owner.password()).expectError(429, "TOO_MANY_ATTEMPTS");
    }

    @Test
    void refusesAFourthRequestForOneAddressWithinTheHourAndKeepsTheThird() {
        Session owner = shops.registerOwner();
        String next = newEmail();
        shops.askForNewEmail(owner, next);
        shops.askForNewEmail(owner, next);
        String third = shops.askForNewEmail(owner, next);

        askForNewEmail(owner, next, owner.password()).expectError(429, "RATE_LIMITED");

        api.post("/auth/email-change/confirm").json(link(third)).send().expect(204);
    }

    /** Someone who knew the old password may have asked for them. */
    @Test
    void endsOpenLinksWhenThePasswordChanges() {
        Session owner = shops.registerOwner();
        String newEmail = shops.askForNewEmail(owner, newEmail());
        String newPassword = shops.askForNewPassword(owner.email());

        api.put("/users/me/password")
                .as(owner)
                .json(passwordChange(owner.password(), NEW_PASSWORD))
                .send()
                .expect(204);

        api.post("/auth/email-change/confirm").json(link(newEmail)).send().expectError(404, "LINK_NOT_VALID");
        reset(newPassword).expectError(404, "LINK_NOT_VALID");
    }

    @Test
    void doesNotTakeALinkForAnotherPurpose() {
        Session owner = shops.registerOwner();
        String newPassword = shops.askForNewPassword(owner.email());

        api.post("/auth/email-change/confirm").json(link(newPassword)).send().expectError(404, "LINK_NOT_VALID");
        confirmRegistration(newPassword).expectError(404, "LINK_NOT_VALID");
        api.post("/auth/invitations/lookup").json(link(newPassword)).send().expectError(404, "LINK_NOT_VALID");
        reset(newPassword).expect(204);
    }

    private ApiResponse ask(String question, String email) {
        return question.equals("/auth/register")
                ? api.post(question).json(registration(email)).send()
                : api.post(question).json(Map.of("email", email)).send();
    }

    private void askForShop(Map<String, Object> registration) {
        api.post("/auth/register").json(registration).send().expect(202);
    }

    private ApiResponse lookUpRegistration(String token) {
        return api.post("/auth/register/lookup").json(link(token)).send();
    }

    private ApiResponse confirmRegistration(String token) {
        return api.post("/auth/register/confirm").json(newShop(token)).send();
    }

    private ApiResponse reset(String token) {
        return api.post("/auth/password-reset/confirm")
                .json(passwordReset(token))
                .send();
    }

    private ApiResponse askForNewEmail(Session caller, String email, String password) {
        return api.post("/users/me/email-change")
                .as(caller)
                .json(emailChange(email, password))
                .send();
    }

    private ApiResponse login(String email, String password) {
        return api.post("/auth/login").json(signIn(email, password)).send();
    }

    /** Without the two that are never the same. */
    private static Map<String, List<String>> headersOf(ApiResponse answer) {
        Map<String, List<String>> headers = new TreeMap<>(answer.headers().map());
        assertThat(headers.keySet()).contains("x-request-id", "date");
        headers.remove("x-request-id");
        headers.remove("date");
        return headers;
    }

    private Map<String, Long> countRows() {
        Map<String, Long> rows = new TreeMap<>();
        jdbc.sql("SELECT relname FROM pg_class WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace")
                .query(String.class)
                .list()
                .forEach(table -> rows.put(table, count(table)));
        return rows;
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private static Map<String, Long> growth(Map<String, Long> before, Map<String, Long> after) {
        Map<String, Long> growth = new TreeMap<>();
        after.forEach((table, rows) -> growth.put(table, rows - before.get(table)));
        return growth;
    }
}
