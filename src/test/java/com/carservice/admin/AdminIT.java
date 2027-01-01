package com.carservice.admin;

import static com.carservice.support.ApiClient.encoded;
import static com.carservice.support.Bodies.closure;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.signIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.message.Messenger;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiClient.Call;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.RegisteredEndpoints;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.Team;
import com.carservice.support.TestAdmins;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import jakarta.annotation.security.PermitAll;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

/** Platform admins and the people of shops share nothing (ADR 0009). */
@IntegrationTest
class AdminIT {

    @Autowired
    private Messenger messenger;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestAdmins admins;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RowQueue queue;

    @Autowired
    private RegisteredEndpoints endpoints;

    @Autowired
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private String token;

    @BeforeEach
    void signInAnAdmin() {
        token = admins.signIn();
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void letsAnAdminIntoNothingOfAShop() {
        List<String> closed = endpoints.names().stream()
                .filter(name -> !name.contains(" /admin/") && !isPublic(name))
                .toList();
        assertThat(closed).hasSizeGreaterThan(50);

        for (String endpoint : closed) {
            as(token, call(endpoint)).send().expectError(401, "UNAUTHENTICATED");
        }
    }

    @Test
    void letsNobodyOfAShopIntoThePlatformArea() {
        Team team = shops.registerTeam();
        List<String> area = endpoints.names().stream()
                .filter(name -> name.contains(" /admin/") && !isPublic(name))
                .toList();
        assertThat(area).hasSize(9);

        for (String endpoint : area) {
            call(endpoint).send().expectError(401, "UNAUTHENTICATED");
            for (Session someone : List.of(team.owner(), team.mechanic(), team.readOnly())) {
                call(endpoint).as(someone).send().expectError(401, "UNAUTHENTICATED");
            }
        }
        api.get("/admin/nothing-here").as(team.owner()).send().expectError(401, "UNAUTHENTICATED");
        as(token, api.get("/admin/nothing-here")).send().expectError(404, "NOT_FOUND");
    }

    @Test
    void knowsTheAccountsOfShopsAsLittleAsTheyKnowThose() {
        Session owner = shops.registerOwner();
        String admin = admins.create();

        api.post("/admin/sessions")
                .json(signIn(owner.email(), owner.password()))
                .send()
                .expectError(401, "INVALID_CREDENTIALS");
        api.post("/auth/login").json(signIn(admin, TestAdmins.PASSWORD)).send().expectError(401, "INVALID_CREDENTIALS");
    }

    @Test
    void endsASessionAfterAnHourOrBySigningOut() {
        String email = admins.create();
        Instant before = clock.instant();
        ApiResponse signedIn = api.post("/admin/sessions")
                .header("Authorization", "Bearer an-old-one")
                .json(signIn(email.toUpperCase(), TestAdmins.PASSWORD))
                .send()
                .expect(201);
        assertThat(signedIn.setCookie("refresh_token")).isEmpty();
        assertThat(Instant.parse(signedIn.json().get("expiresAt").stringValue()))
                .isBetween(before.plus(Duration.ofHours(1)), clock.instant().plus(Duration.ofHours(1)));
        String first = signedIn.json().get("token").stringValue();
        String second = admins.signIn(email);
        // Whoever reads the database cannot use what is in there.
        assertThat(jdbc.sql("SELECT count(*) FROM platform_admin_sessions WHERE token_hash IN (?, ?)")
                        .params(first, second)
                        .query(Long.class)
                        .single())
                .isZero();

        as(first, api.delete("/admin/sessions/current")).send().expect(204);

        as(first, api.get("/admin/shops")).send().expectError(401, "UNAUTHENTICATED");
        as(second, api.get("/admin/shops")).send().expect(200);
        clock.advance(Duration.ofHours(1));
        as(second, api.get("/admin/shops")).send().expectError(401, "UNAUTHENTICATED");
    }

    @Test
    void locksAnAdminAfterFiveWrongPasswordsApartFromTheShops() {
        Session owner = shops.registerOwner();
        String admin = admins.create();
        for (String email : List.of(admin, owner.email())) {
            for (int i = 0; i < 5; i++) {
                api.post("/admin/sessions").json(signIn(email, "gresit")).send().expect(401);
            }
        }

        api.post("/admin/sessions")
                .json(signIn(admin, TestAdmins.PASSWORD))
                .send()
                .expectError(429, "TOO_MANY_ATTEMPTS");
        shops.signIn(owner.email(), owner.password());
        clock.advance(Duration.ofMinutes(16));
        admins.signIn(admin);
    }

    /** create-admin.sh changes the password first, and then ends the sessions. */
    @Test
    void leavesNoSessionOfAnOldPassword() {
        String admin = admins.create();
        UUID id = jdbc.sql("SELECT id FROM platform_admins WHERE email = ?")
                .param(admin)
                .query(UUID.class)
                .single();

        List<ApiResponse> answers = queue.at(
                "platform_admins",
                id,
                List.of(
                        () -> {
                            jdbc.sql("UPDATE platform_admins SET password_hash = 'other' WHERE id = ?")
                                    .param(id)
                                    .update();
                            return null;
                        },
                        () -> api.post("/admin/sessions")
                                .json(signIn(admin, TestAdmins.PASSWORD))
                                .send()));

        answers.getLast().expectError(401, "INVALID_CREDENTIALS");
    }

    @Test
    void showsTheNameOfAShopAndNumbersAndNothingElse() {
        String name = "Atelier " + UUID.randomUUID();
        Session owner = shops.registerOwner();
        rename(owner, name);
        shops.addColleague(owner, "MECHANIC");
        UUID car = shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop"));
        api.delete("/vehicles/" + shops.addVehicle(owner)).as(owner).send().expect(204);
        shops.addWork(owner, car);
        shops.addFile(owner, car);
        addMessage(owner, 2, 29);
        addMessage(owner, 1, 0);
        addMessage(owner, 2, 31);

        JsonNode page = list("?q=" + encoded(name)).json();

        assertThat(page.get("totalItems").longValue()).isEqualTo(1);
        JsonNode shop = page.get("items").get(0);
        assertThat(shop.propertyNames())
                .containsExactlyInAnyOrder(
                        "id",
                        "name",
                        "state",
                        "createdAt",
                        "lastSignInAt",
                        "users",
                        "customers",
                        "vehicles",
                        "serviceRecords",
                        "storedBytes",
                        "smsLast30Days",
                        "messagesSentLast30Days",
                        "messagesRefusedLast30Days",
                        "customersStoppedLast30Days",
                        "version");
        assertThat(shop.get("id").stringValue()).isEqualTo(owner.shopId().toString());
        assertThat(shop.get("users").intValue()).isEqualTo(2);
        assertThat(shop.get("customers").intValue()).isEqualTo(1);
        assertThat(shop.get("vehicles").intValue()).isEqualTo(1);
        assertThat(shop.get("serviceRecords").intValue()).isEqualTo(1);
        assertThat(shop.get("storedBytes").intValue()).isPositive();
        assertThat(shop.get("smsLast30Days").intValue()).isEqualTo(3);
        // The page of the one shop says the same, whatever has happened to it.
        assertThat(as(token, api.get("/admin/shops/" + owner.shopId()))
                        .send()
                        .expect(200)
                        .json())
                .isEqualTo(shop);
        close(owner);
        JsonNode closed = as(token, api.get("/admin/shops/" + owner.shopId()))
                .send()
                .expect(200)
                .json();
        assertThat(closed.get("state").stringValue()).isEqualTo("CLOSED");
        assertThat(closed.has("closedAt")).isTrue();
        as(token, api.get("/admin/shops/" + UUID.randomUUID())).send().expectError(404, "SHOP_NOT_FOUND");
    }

    @Test
    void searchesFiltersAndSortsShops() {
        String mark = "Grup" + UUID.randomUUID().toString().substring(0, 8);
        Session third = shops.registerOwner();
        rename(third, mark + " Țăndărică");
        Session first = shops.registerOwner();
        rename(first, mark + " Șurub");
        Session second = shops.registerOwner();
        rename(second, "Tablă " + mark);
        close(second);
        suspend(first, "Trimite spam").expect(200);

        assertThat(list("?sort=NAME&direction=ASC&q=" + mark).items("name"))
                .containsExactly(mark + " Șurub", mark + " Țăndărică", "Tablă " + mark);
        assertThat(list("?q=" + mark).items("name")).startsWith("Tablă " + mark);
        assertThat(list("?size=1&page=1&direction=ASC&q=" + mark).items("name")).containsExactly(mark + " Șurub");
        assertThat(list("?q=tanda+" + mark).items("name")).containsExactly(mark + " Țăndărică");
        assertThat(list("?state=ACTIVE&q=" + mark).items("name")).containsExactly(mark + " Țăndărică");
        assertThat(list("?state=SUSPENDED&q=" + mark).items("name")).containsExactly(mark + " Șurub");
        assertThat(list("?state=CLOSED&q=" + mark).items("state")).containsExactly("CLOSED");
        assertThat(list("?q=%25").items("name")).isEmpty();
        as(token, api.get("/admin/shops?state=closed"))
                .send()
                .expectError(400, "VALIDATION_FAILED", "state INVALID_VALUE");
    }

    @Test
    void locksAShopOutAtOnceAndLetsItBackIn() {
        Session owner = shops.registerOwner();
        String shared = shops.share(owner, shops.addVehicle(owner));
        Session neighbour = shops.registerOwner();

        assertThat(suspend(owner, "Trimite spam")
                        .expect(200)
                        .json()
                        .get("state")
                        .stringValue())
                .isEqualTo("SUSPENDED");

        api.get("/shop").as(owner).send().expectError(401, "UNAUTHENTICATED");
        api.post("/share/report").json(link(shared)).send().expectError(404, "LINK_NOT_VALID");
        api.post("/auth/login")
                .json(signIn(owner.email(), owner.password()))
                .send()
                .expectError(403, "SHOP_SUSPENDED");
        api.get("/shop").as(neighbour).send().expect(200);
        // Twice is as good as once.
        List<String> before = rows.of(owner.shopId());
        suspend(owner, "Încă o dată").expect(200);
        assertThat(rows.of(owner.shopId())).isEqualTo(before);

        reactivate(owner, "S-a lămurit").expect(200);

        api.get("/shop").as(owner).send().expectError(401, "UNAUTHENTICATED");
        Session back = shops.signIn(owner.email(), owner.password());
        api.post("/share/report").json(link(shared)).send().expect(200);
        ApiResponse log = api.get("/audit-log?subjectId=" + owner.shopId())
                .as(back)
                .send()
                .expect(200);
        assertThat(log.items("action")).startsWith("REACTIVATED", "SUSPENDED");
        assertThat(log.json().get("items").get(0).get("actor").stringValue()).isEqualTo("PLATFORM_ADMIN");
        assertThat(log.json().get("items").get(0).get("reason").stringValue()).isEqualTo("S-a lămurit");
        assertThat(log.json().get("items").get(0).has("user")).isFalse();
    }

    /** Numbers and nothing else: no address, no name, no word of a message. */
    @Test
    void countsWhatAShopSendsAndWhatComesBack() {
        Session owner = shops.registerOwner();
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        String stop = messenger.sendALink(owner.shopId(), customer, shops.addVehicle(owner, customer));
        insert(owner, "EMAIL", "UNKNOWN", null, 1, 29);
        insert(owner, "SMS", "SENT", null, 1, 31);
        insert(owner, "PHONE", "SENT", null, 0, 1);
        insert(owner, "SMS", "FAILED", "ADDRESS_REFUSED", 1, 2);
        // A landline: nobody was asked.
        insert(owner, "SMS", "FAILED", "ADDRESS_REFUSED", 0, 2);
        insert(owner, "EMAIL", "FAILED", "GAVE_UP", 3, 2);
        api.post("/messages/link/stop").json(link(stop)).send().expect(204);
        // Ticked again, which hides nothing.
        api.put("/customers/" + customer)
                .as(owner)
                .json(Bodies.customerChange(1))
                .send()
                .expect(200);

        JsonNode shop = as(token, api.get("/admin/shops/" + owner.shopId()))
                .send()
                .expect(200)
                .json();

        assertThat(shop.get("messagesSentLast30Days").intValue()).isEqualTo(2);
        assertThat(shop.get("messagesRefusedLast30Days").intValue()).isEqualTo(1);
        assertThat(shop.get("customersStoppedLast30Days").intValue()).isEqualTo(1);
    }

    @Test
    void stopsTheMessagesOfAShopAndNothingElse() {
        Session owner = shops.registerOwner();

        JsonNode blocked = change("messages/block", owner.shopId(), "Trimite spam", versionOf(owner.shopId()))
                .expect(200)
                .json();

        assertThat(blocked.get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(blocked.has("messagesBlockedAt")).isTrue();
        List<String> before = rows.of(owner.shopId());
        change("messages/block", owner.shopId(), "Încă o dată", versionOf(owner.shopId()))
                .expect(200);
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        // They stay signed in, see it, and may still choose.
        assertThat(api.get("/shop/settings").as(owner).send().expect(200).text())
                .contains("\"barrier\":\"BLOCKED_BY_PLATFORM\"");
        shops.tellCustomersAbout(owner, "INSPECTION");

        JsonNode allowed = change("messages/allow", owner.shopId(), "S-a lămurit", versionOf(owner.shopId()))
                .expect(200)
                .json();

        assertThat(allowed.has("messagesBlockedAt")).isFalse();
        assertThat(api.get("/shop/settings").as(owner).send().expect(200).text())
                .contains("\"notices\":[\"INSPECTION\"]")
                .doesNotContain("barrier");
        ApiResponse log = api.get("/audit-log?subjectId=" + owner.shopId())
                .as(owner)
                .send()
                .expect(200);
        assertThat(log.items("action")).startsWith("MESSAGES_ALLOWED").contains("MESSAGES_BLOCKED");
        assertThat(log.json().get("items").get(0).get("actor").stringValue()).isEqualTo("PLATFORM_ADMIN");
        assertThat(log.json().get("items").get(0).get("reason").stringValue()).isEqualTo("S-a lămurit");
    }

    private void insert(Session owner, String channel, String status, String reason, int attempts, int daysAgo) {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, reason, due_at, expires_at, attempts,
                                                       parts, created_at)
                        SELECT gen_random_uuid(), ?, 'INSPECTION', ?, ?, ?, at, at, ?, 0, at
                          FROM (SELECT now() - make_interval(days => ?) AS at) AS sent""")
                .params(owner.shopId(), channel, status, reason, attempts, daysAgo)
                .update();
    }

    @Test
    void opensAClosedShopAgainWithEverythingInIt() {
        Session owner = shops.registerOwner();
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        close(owner);
        ApiResponse suspended = suspend(owner, "Oricum e închis").expect(200);
        assertThat(suspended.json().get("state").stringValue()).isEqualTo("CLOSED");
        assertThat(suspended.json().has("closedAt")).isTrue();

        ApiResponse opened = reactivate(owner, "Proprietarul s-a răzgândit").expect(200);

        assertThat(opened.json().get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(opened.json().has("closedAt")).isFalse();
        Session back = shops.signIn(owner.email(), owner.password());
        api.get("/customers/" + customer).as(back).send().expect(200);
    }

    @Test
    void refusesAnOldVersionAndAShopThatDoesNotExist() {
        Session owner = shops.registerOwner();
        int version = versionOf(owner.shopId());
        rename(owner, "Atelier Sud");

        change("suspend", owner.shopId(), "Trimite spam", version).expectError(409, "STALE_VERSION");
        change("suspend", UUID.randomUUID(), "Trimite spam", 0).expectError(404, "SHOP_NOT_FOUND");
        change("reactivate", UUID.randomUUID(), "Trimite spam", 0).expectError(404, "SHOP_NOT_FOUND");
        api.get("/shop").as(owner).send().expect(200);
    }

    /** Otherwise that session would be back when the shop is. */
    @Test
    void leavesNoSessionOfSomeoneWhoSignsInMeanwhile() {
        Session owner = shops.registerOwner();
        int version = versionOf(owner.shopId());

        List<ApiResponse> answers = queue.at(
                "users",
                owner.userId(),
                List.of(
                        () -> api.post("/auth/login")
                                .json(signIn(owner.email(), owner.password()))
                                .send(),
                        () -> change("suspend", owner.shopId(), "Trimite spam", version)));

        answers.getFirst().expect(200);
        answers.getLast().expect(200);
        assertThat(jdbc.sql("SELECT count(*) FROM user_sessions WHERE shop_id = ? AND revoked_at IS NULL")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isZero();
    }

    /** From the code, like the endpoints themselves. */
    private boolean isPublic(String name) {
        return requestMappingHandlerMapping.getHandlerMethods().entrySet().stream()
                .filter(entry -> entry.getValue().hasMethodAnnotation(PermitAll.class))
                .anyMatch(entry -> entry.getKey().getMethodsCondition().getMethods().stream()
                        .anyMatch(method -> entry.getKey().getPatternValues().stream()
                                .anyMatch(path -> name.equals(method + " " + path.replace("/api/v1", "")))));
    }

    private Call call(String endpoint) {
        String[] parts = endpoint.split(" ");
        return api.call(
                parts[0], parts[1].replaceAll("\\{\\w+}", UUID.randomUUID().toString()));
    }

    private static Call as(String token, Call call) {
        return call.header("Authorization", "Bearer " + token);
    }

    private ApiResponse list(String query) {
        return as(token, api.get("/admin/shops" + query)).send().expect(200);
    }

    private ApiResponse suspend(Session owner, String reason) {
        return change("suspend", owner.shopId(), reason, versionOf(owner.shopId()));
    }

    private ApiResponse reactivate(Session owner, String reason) {
        return change("reactivate", owner.shopId(), reason, versionOf(owner.shopId()));
    }

    private ApiResponse change(String what, UUID shop, String reason, int version) {
        return as(token, api.post("/admin/shops/" + shop + "/" + what))
                .json(Map.of("reason", reason, "version", version))
                .send();
    }

    private int versionOf(UUID shop) {
        return jdbc.sql("SELECT version FROM shops WHERE id = ?")
                .param(shop)
                .query(Integer.class)
                .single();
    }

    private void rename(Session owner, String name) {
        jdbc.sql("UPDATE shops SET name = ?, version = version + 1 WHERE id = ?")
                .params(name, owner.shopId())
                .update();
    }

    private void close(Session owner) {
        api.post("/shop/closure")
                .as(owner)
                .json(closure(owner.password()))
                .send()
                .expect(200);
    }

    /** An SMS of so many parts. Nothing sends one yet. */
    private void addMessage(Session owner, int parts, int daysAgo) {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, due_at, expires_at, attempts, parts,
                                                       created_at)
                        SELECT gen_random_uuid(), ?, 'INSPECTION', 'SMS', 'SENT', day, day, 1, ?, day
                          FROM (SELECT now() - make_interval(days => ?) AS day) AS sent""").params(owner.shopId(), parts, daysAgo).update();
    }
}
