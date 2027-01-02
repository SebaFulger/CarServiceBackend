package com.carservice.message;

import static com.carservice.support.Bodies.customerChange;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** The page behind the link in every message, for people who have never seen us (ADR 0024). */
@IntegrationTest
class MessageLinkIT {

    /** More than there are connections to the database. */
    private static final int MANY = 20;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private ShopRows rows;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DataSource dataSource;

    private Session owner;
    private UUID ana;
    private UUID car;
    private String token;

    @BeforeEach
    void sendAnaALink() {
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "ROAD_TAX");
        ana = api.post("/customers")
                .as(owner)
                .json(with(Bodies.newCustomer(), "marketingConsent", true))
                .send()
                .expect(201)
                .id();
        car = shops.addVehicle(owner, ana);
        token = messenger.sendALink(owner.shopId(), ana, car);
    }

    @Test
    void namesTheShopAndNothingAboutTheCustomerAndChangesNothing() {
        List<String> before = rows.of(owner.shopId());

        assertThat(lookUp(token).expect(200).text()).isEqualTo("""
                {"shopName":"Auto Popescu","shopPhone":"0700 000 100","language":"RO","stopped":false}""");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @Test
    void takesBackAllThreeConsentsAtOnceAndSaysThatItWasTheCustomer() {
        jdbc.sql("""
                        UPDATE customer_messages SET status = 'WAITING', occasion = '2030-01-31/7' WHERE shop_id = ?""").param(owner.shopId()).update();

        assertThat(stop(token).expect(204).text()).isEmpty();

        JsonNode customer = customer();
        for (String consent : List.of("smsConsentAt", "emailConsentAt", "marketingConsentAt")) {
            assertThat(customer.has(consent)).as(consent).isFalse();
        }
        assertThat(customer.has("messagesStoppedAt")).isTrue();
        assertThat(lookUp(token).expect(200).json().get("stopped").booleanValue())
                .isTrue();
        assertThat(jdbc.sql("SELECT status || ' ' || reason FROM customer_messages WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(String.class)
                        .list())
                .containsExactly("SKIPPED STOPPED");
        JsonNode entry = api.get("/audit-log?action=UPDATED&subjectId=" + ana)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items")
                .get(0);
        assertThat(entry.get("actor").stringValue()).isEqualTo("CUSTOMER");
        assertThat(entry.has("userId")).isFalse();
        assertThat(entry.get("changes").toString()).isEqualTo("""
                [{"field":"smsConsent","before":"true","after":"false"},\
                {"field":"emailConsent","before":"true","after":"false"},\
                {"field":"marketingConsent","before":"true","after":"false"}]""");
    }

    /** Also twice at the same moment. */
    @Test
    void doesNothingTheSecondTime() {
        assertThat(Race.of(5, () -> stop(token))).allSatisfy(answer -> answer.expect(204));
        List<String> before = rows.of(owner.shopId());

        stop(token).expect(204);

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        assertThat(before.stream().filter(row -> row.contains("\"actor_kind\": \"CUSTOMER\"")))
                .hasSize(1);
    }

    /** As in the audit, where a few more than there are connections left none for anybody else. */
    @Test
    void leavesRoomForOtherShopsHoweverManyPressItAtOnce() {
        Session other = shops.registerOwner();
        var transaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        try (var threads = Executors.newFixedThreadPool(MANY)) {
            List<Future<ApiResponse>> stops = transaction.execute(status -> {
                jdbc.sql("SELECT id FROM shop_settings WHERE shop_id = ? FOR UPDATE")
                        .param(owner.shopId())
                        .query(UUID.class)
                        .single();
                List<Future<ApiResponse>> sent = Stream.generate(() -> threads.submit(() -> stop(token)))
                        .limit(MANY)
                        .toList();
                // With the connection of this thread, because there may be no other one left.
                await().pollInSameThread()
                        .until(() -> jdbc.sql("SELECT EXISTS (SELECT FROM pg_locks WHERE NOT granted)")
                                .query(Boolean.class)
                                .single());

                for (int i = 0; i < MANY; i++) {
                    api.get("/shop").as(other).send().expect(200);
                }
                return sent;
            });

            assertThat(stops)
                    .extracting(stop -> stop.get().status())
                    .contains(204)
                    .isSubsetOf(204, 429);
        }
    }

    /** Whoever had the form open saw the consents, and must not give them back without having seen this. */
    @Test
    void refusesAFormThatWasOpenedBefore() {
        stop(token).expect(204);

        api.put("/customers/" + ana).as(owner).json(customerChange(0)).send().expectError(409, "STALE_VERSION");

        api.put("/customers/" + ana)
                .as(owner)
                .json(with(with(customerChange(1), "smsConsent", false), "emailConsent", false))
                .send()
                .expect(200);
        assertThat(customer().has("messagesStoppedAt")).isTrue();
        api.put("/customers/" + ana).as(owner).json(customerChange(2)).send().expect(200);
        assertThat(customer().has("messagesStoppedAt")).isFalse();
        assertThat(lookUp(token).expect(200).json().get("stopped").booleanValue())
                .isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"SUSPENDED", "CLOSED"})
    void worksWhateverTheShopIs(String state) {
        jdbc.sql("UPDATE shops SET status = 'SUSPENDED', closed_at = CASE WHEN ? THEN now() END WHERE id = ?")
                .params(state.equals("CLOSED"), owner.shopId())
                .update();

        lookUp(token).expect(200);
        stop(token).expect(204);

        assertThat(jdbc.sql("SELECT messages_stopped_at IS NOT NULL FROM customers WHERE id = ?")
                        .param(ana)
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    /** One that never existed, one with a letter changed, and one of somebody who was erased. */
    @Test
    void answersEveryLinkThatDoesNotWorkInTheSameWay() {
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        String erased = messenger.sendALink(owner.shopId(), dan, shops.addVehicle(owner, dan));
        lookUp(erased).expect(200);
        shops.eraseCustomer(owner, dan);
        String changed = (token.charAt(0) == 'A' ? 'B' : 'A') + token.substring(1);
        String ofAnotherKind = shops.share(owner, car);
        List<String> before = rows.of(owner.shopId());

        for (String path : List.of("/messages/link/lookup", "/messages/link/stop")) {
            List<ApiResponse> answers =
                    List.of(erased, changed, LinkToken.next(), "x", "Ana Pop?", ofAnotherKind).stream()
                            .map(wrong ->
                                    api.post(path).json(link(wrong)).send().expectError(404, "LINK_NOT_VALID"))
                            .toList();

            assertThat(answers)
                    .extracting(ApiResponse::textWithoutRequestId)
                    .containsOnly(answers.getFirst().textWithoutRequestId());
        }

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    /** The same person can be a customer of two shops, with one address. */
    @Test
    void stopsOnlyTheShopThatHasWritten() {
        Session other = shops.registerOwner();
        UUID there = shops.addCustomer(other, "Ana Pop");
        List<String> before = rows.of(other.shopId());

        stop(token).expect(204);

        assertThat(rows.of(other.shopId())).isEqualTo(before);
        assertThat(there).isNotEqualTo(ana);
    }

    @Test
    void keepsOnlyAHashOfTheToken() {
        assertThat(jdbc.sql("SELECT to_jsonb(m)::text FROM customer_messages m WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(String.class)
                        .single())
                .doesNotContain(token);
        assertThat(LinkToken.next()).matches("[A-Za-z0-9_-]{22}").isNotEqualTo(LinkToken.next());
    }

    private JsonNode customer() {
        return api.get("/customers/" + ana).as(owner).send().expect(200).json();
    }

    private ApiResponse lookUp(String linkToken) {
        return api.post("/messages/link/lookup").json(link(linkToken)).send();
    }

    private ApiResponse stop(String linkToken) {
        return api.post("/messages/link/stop").json(link(linkToken)).send();
    }
}
