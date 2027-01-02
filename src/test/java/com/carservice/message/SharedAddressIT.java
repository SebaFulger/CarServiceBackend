package com.carservice.message;

import static com.carservice.support.Bodies.customerChange;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer;
import com.carservice.support.Mailbox;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** A person says no and has enough, and not a row: couples share an address, and duplicates happen (ADR 0024). */
@IntegrationTest
class SharedAddressIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private MailServer server;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private final String email = Bodies.newEmail();
    private Session owner;

    @BeforeEach
    void openAShop() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION");
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void writesAtMostFiveTimesADayToOneAddressWhoeverHasIt() {
        for (int i = 0; i < 7; i++) {
            addCar(shops.addCustomerWithEmail(owner, email));
        }
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(5);
        assertThat(jdbc.sql("SELECT count(*) FROM customer_messages WHERE shop_id = ? AND reason = 'CUSTOMER_LIMIT'")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isEqualTo(2);
    }

    /** One has the address in capitals, one only shares the phone, and somebody else shares nothing. */
    @Test
    void stopsForEverybodyWithTheSameAddress() {
        UUID ana = addCustomer(email);
        UUID again = addCustomer(email.toUpperCase());
        UUID samePhone = add(with(with(newCustomer(), "email", null), "phone", "+40 755 000 111"));
        UUID other = add(with(with(newCustomer(), "email", Bodies.newEmail()), "phone", "0766 000 111"));
        UUID car = addCar(ana);
        addCar(again);
        messenger.planFor(owner.shopId());
        String token = messenger.sendALink(owner.shopId(), ana, car);

        assertThat(lookUp(token)).isFalse();
        api.post("/messages/link/stop").json(link(token)).send().expect(204);

        assertThat(lookUp(token)).isTrue();
        for (UUID stopped : List.of(ana, again, samePhone)) {
            JsonNode customer = get(stopped);
            assertThat(customer.has("messagesStoppedAt")).isTrue();
            assertThat(customer.has("emailConsentAt") || customer.has("smsConsentAt"))
                    .isFalse();
            assertThat(api.get("/audit-log?action=UPDATED&subjectId=" + stopped)
                            .as(owner)
                            .send()
                            .expect(200)
                            .text())
                    .contains("\"actor\":\"CUSTOMER\"");
        }
        assertThat(get(other).has("smsConsentAt")).isTrue();
        messenger.send();
        assertThat(mailbox.unopened(email)).isEmpty();

        // Somebody has ticked it again for one of them, and then it counts.
        api.put("/customers/" + again)
                .as(owner)
                .json(with(customerChange(1), "email", email))
                .send()
                .expect(200);
        assertThat(lookUp(token)).isFalse();
    }

    /** More than fit into one transaction, and both links at the same moment. */
    @Test
    void stopsForAnyNumberOfDuplicates() {
        UUID ana = addCustomer(email);
        UUID again = addCustomer(email);
        jdbc.sql("""
                        INSERT INTO customers (id, shop_id, name, email, email_consent_at, version, created_at, updated_at)
                        SELECT gen_random_uuid(), ?, 'n' || i, ?, now(), 0, now(), now() FROM generate_series(1, 450) AS i""").params(owner.shopId(), email).update();
        String one = messenger.sendALink(owner.shopId(), ana, addCar(ana));
        String other = messenger.sendALink(owner.shopId(), again, addCar(again));

        assertThat(Race.between(() -> stop(one), () -> stop(other), () -> stop(one), () -> stop(other)))
                .allSatisfy(answer -> answer.expect(204));

        assertThat(jdbc.sql("SELECT count(*) FROM customers WHERE shop_id = ? AND messages_stopped_at IS NULL")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE shop_id = ? AND actor_kind = 'CUSTOMER'")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isEqualTo(452);
    }

    /** The seven of the audit, where 8 emails arrived on a day, and six of them still agreed after the stop. */
    @Test
    void takesOneMailboxForOneHoweverItIsSpelled() {
        String name = "ana" + UUID.randomUUID().toString().substring(0, 8);
        List<UUID> spellings = Stream.of(
                        "%s@gmail.com",
                        "a.%s@gmail.com",
                        "a%s@gmail.com",
                        "a.%s+1@gmail.com",
                        "a%s+2@gmail.com",
                        "a.%s@googlemail.com",
                        "A.%s+x@GoogleMail.com")
                .map(spelling -> add(with(
                        with(with(newCustomer(), "email", spelling.replace("%s", name)), "phone", Bodies.newPhone()),
                        "smsConsent",
                        false)))
                .toList();
        List<UUID> same = spellings.subList(1, spellings.size());
        UUID firstCar = null;
        for (UUID customer : same) {
            UUID car = addCar(customer);
            addCar(customer);
            firstCar = firstCar == null ? car : firstCar;
        }
        messenger.planAndSend(owner.shopId());

        assertThat(jdbc.sql("SELECT count(*) FROM customer_messages WHERE shop_id = ? AND status = 'SENT'")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isEqualTo(5);

        String token = messenger.sendALink(owner.shopId(), same.getFirst(), firstCar);
        stop(token).expect(204);

        assertThat(same).allMatch(customer -> get(customer).has("messagesStoppedAt"));
        assertThat(get(spellings.getFirst()).has("messagesStoppedAt")).isFalse();
        assertThat(get(same.getLast()).get("email").stringValue()).contains("+x@");
    }

    /** Many servers know ion@ and refuse ion+service@, and one customer must not close the mailbox of another. */
    @Test
    void closesOnlyTheSpellingThatWasRefused() {
        String name = "ion" + UUID.randomUUID().toString().substring(0, 8);
        String refused = name + "+service@firma.test";
        UUID tagged = shops.addCustomerWithEmail(owner, refused.toUpperCase());
        addCar(tagged);
        server.refuse(refused, "550 5.1.1 unknown");
        messenger.planAndSend(owner.shopId());
        UUID plain = shops.addCustomerWithEmail(owner, name + "@firma.test");
        addCar(plain);
        messenger.planAndSend(owner.shopId());

        assertThat(reachOf(tagged).get("barrier").stringValue()).isEqualTo("ADDRESS_REFUSED");
        assertThat(reachOf(plain).get("channel").stringValue()).isEqualTo("EMAIL");
        assertThat(mailbox.unopened(name + "@firma.test")).hasSize(1);
    }

    @Test
    void writesNoMoreToAnAddressThatWasRefusedForAnother() {
        addCar(shops.addCustomerWithEmail(owner, email));
        server.refuse(email, "550 5.1.1 unknown");
        messenger.planAndSend(owner.shopId());
        server.takeAgain(email);

        addCar(shops.addCustomerWithEmail(owner, email));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM customer_messages WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isOne();
    }

    private JsonNode reachOf(UUID customer) {
        return api.get("/customers/" + customer + "/reach")
                .as(owner)
                .send()
                .expect(200)
                .json();
    }

    private ApiResponse stop(String token) {
        return api.post("/messages/link/stop").json(link(token)).send();
    }

    private boolean lookUp(String token) {
        return api.post("/messages/link/lookup")
                .json(link(token))
                .send()
                .expect(200)
                .json()
                .get("stopped")
                .booleanValue();
    }

    private UUID addCustomer(String address) {
        return add(with(with(newCustomer(), "email", address), "phone", "0755 000 111"));
    }

    private UUID add(Map<String, Object> customer) {
        return api.post("/customers")
                .as(owner)
                .json(customer)
                .send()
                .expect(201)
                .id();
    }

    private JsonNode get(UUID customer) {
        return api.get("/customers/" + customer).as(owner).send().expect(200).json();
    }

    private UUID addCar(UUID customer) {
        return api.post("/vehicles")
                .as(owner)
                .json(with(with(newVehicle(), "customerId", customer), "inspectionExpiresOn", "2027-02-11"))
                .send()
                .expect(201)
                .id();
    }
}
