package com.carservice.customer;

import static com.carservice.support.ApiClient.encoded;
import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class CustomerIT {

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
    void storesACustomer() {
        clock.moveTo(Instant.parse("2027-03-02T08:00:00Z"));
        Session mechanic = shops.registerTeam().mechanic();

        ApiResponse created = create(mechanic, with(newCustomer(), "email", "Ana.Pop@Client.TEST"))
                .expect(201);

        JsonNode customer = created.json();
        assertThat(customer.propertyNames())
                .containsExactlyInAnyOrder(
                        "id",
                        "name",
                        "phone",
                        "email",
                        "address",
                        "notes",
                        "preferredChannel",
                        "smsConsentAt",
                        "emailConsentAt",
                        "vehicleCount",
                        "createdAt",
                        "updatedAt",
                        "version");
        assertThat(customer.get("email").stringValue()).isEqualTo("ana.pop@client.test");
        assertThat(customer.get("phone").stringValue()).isEqualTo("0700 000 102");
        assertThat(customer.get("smsConsentAt").stringValue()).startsWith("2027-03-02T08:0");
        assertThat(customer.get("vehicleCount").intValue()).isZero();
        assertThat(get(mechanic, created.id()).expect(200).json()).isEqualTo(customer);
    }

    @Test
    void replacesTheDetailsAndKeepsTheTimeOfAConsent() {
        clock.moveTo(Instant.parse("2027-03-02T08:00:00Z"));
        Session owner = shops.registerOwner();
        UUID id = create(owner, newCustomer()).expect(201).id();
        clock.moveTo(Instant.parse("2027-03-02T08:10:00Z"));

        JsonNode updated = update(
                        owner,
                        id,
                        Map.of(
                                "name",
                                "Ana Popescu",
                                "phone",
                                "0700 000 102",
                                "smsConsent",
                                true,
                                "marketingConsent",
                                true,
                                "version",
                                0))
                .expect(200)
                .json();

        assertThat(updated.propertyNames())
                .containsExactlyInAnyOrder(
                        "id",
                        "name",
                        "phone",
                        "smsConsentAt",
                        "marketingConsentAt",
                        "vehicleCount",
                        "createdAt",
                        "updatedAt",
                        "version");
        assertThat(updated.get("smsConsentAt").stringValue()).startsWith("2027-03-02T08:0");
        assertThat(updated.get("marketingConsentAt").stringValue()).startsWith("2027-03-02T08:1");
        assertThat(updated.get("version").intValue()).isEqualTo(1);
        update(owner, id, Map.of("name", "Ana", "version", 0)).expectError(409, "STALE_VERSION");
    }

    @Test
    void hidesAnArchivedCustomerUntilTheyAreRestored() {
        Session owner = shops.registerOwner();
        UUID ana = create(owner, newCustomer()).expect(201).id();
        create(owner, Map.of("name", "Dan Rus")).expect(201);

        JsonNode archived = post(owner, ana, "archive").expect(200).json();

        assertThat(names(owner, "")).containsExactly("Dan Rus");
        assertThat(names(owner, "?archived=false")).containsExactly("Dan Rus");
        assertThat(names(owner, "?archived=true")).containsExactly("Ana Pop");
        assertThat(names(owner, "?archived=true&q=dan")).isEmpty();
        assertThat(get(owner, ana).expect(200).json()).isEqualTo(archived);
        assertThat(archived.has("archivedAt")).isTrue();
        // The second time it is the same answer, version included.
        assertThat(post(owner, ana, "archive").expect(200).json()).isEqualTo(archived);

        JsonNode restored = post(owner, ana, "restore").expect(200).json();

        assertThat(restored.has("archivedAt")).isFalse();
        assertThat(post(owner, ana, "restore").expect(200).json()).isEqualTo(restored);
        assertThat(names(owner, "")).containsExactly("Ana Pop", "Dan Rus");
    }

    @ParameterizedTest
    @CsvSource({
        "stefan, Ștefan Țurcan",
        "TURCAN ștefan, Ștefan Țurcan",
        "0744123456, Ștefan Țurcan",
        "+40 744 123 456, Ștefan Țurcan",
        "744.123, Ștefan Țurcan",
        "ana.pop@client, Ana Pop",
        "0700 000 102, Ana Pop"
    })
    void findsACustomerByNamePhoneOrEmail(String text, String name) {
        Session owner = shops.registerOwner();
        create(owner, Map.of("name", "Ștefan Țurcan", "phone", "+40 744 123 456"))
                .expect(201);
        create(owner, newCustomer()).expect(201);

        assertThat(names(owner, "?q=" + encoded(text))).containsExactly(name);
    }

    @Test
    void sortsNamesInRomanian() {
        Session owner = shops.registerOwner();
        for (String name : List.of("Zamfir Ene", "Țurcanu Mihai", "Tănase Dan")) {
            create(owner, Map.of("name", name)).expect(201);
        }

        assertThat(names(owner, "")).containsExactly("Tănase Dan", "Țurcanu Mihai", "Zamfir Ene");
        assertThat(names(owner, "?sort=CREATED_AT&direction=DESC"))
                .containsExactly("Tănase Dan", "Țurcanu Mihai", "Zamfir Ene");
    }

    @Test
    void letsTwoCustomersShareANameAndAPhone() {
        Session owner = shops.registerOwner();
        create(owner, newCustomer()).expect(201);
        create(owner, newCustomer()).expect(201);

        assertThat(names(owner, "")).containsExactly("Ana Pop", "Ana Pop");
    }

    @ParameterizedTest
    @ValueSource(strings = {"maybe", "2", "archived"})
    void refusesAFilterThatIsNeitherTrueNorFalse(String value) {
        api.get("/customers?archived=" + value)
                .as(shops.registerOwner())
                .send()
                .expectError(400, "VALIDATION_FAILED", "archived INVALID_FORMAT");
    }

    private ApiResponse create(Session caller, Map<String, Object> customer) {
        return api.post("/customers").as(caller).json(customer).send();
    }

    private ApiResponse get(Session caller, UUID id) {
        return api.get("/customers/" + id).as(caller).send();
    }

    private ApiResponse update(Session caller, UUID id, Map<String, Object> customer) {
        return api.put("/customers/" + id).as(caller).json(customer).send();
    }

    private ApiResponse post(Session caller, UUID id, String what) {
        return api.post("/customers/" + id + "/" + what).as(caller).send();
    }

    private List<String> names(Session caller, String query) {
        return api.get("/customers" + query).as(caller).send().expect(200).items("name");
    }
}
