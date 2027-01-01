package com.carservice.customer;

import static com.carservice.support.Bodies.customerChange;
import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** What the law asks of a consent, and what a reader expects of a list of names. */
@IntegrationTest
class CustomerRulesIT {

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
    void forgetsAConsentThatIsTakenBackAndNotesTheTimeOfANewOne() {
        clock.moveTo(Instant.parse("2027-03-02T08:00:00Z"));
        Session owner = shops.registerOwner();
        String path = "/customers/"
                + api.post("/customers")
                        .as(owner)
                        .json(newCustomer())
                        .send()
                        .expect(201)
                        .id();

        JsonNode takenBack = put(owner, path, with(customerChange(0), "smsConsent", false));
        assertThat(takenBack.has("smsConsentAt")).isFalse();
        assertThat(takenBack.get("emailConsentAt").stringValue()).startsWith("2027-03-02T08:0");

        clock.moveTo(Instant.parse("2027-03-02T08:10:00Z"));
        JsonNode givenAgain = put(owner, path, customerChange(1));
        assertThat(givenAgain.get("smsConsentAt").stringValue()).startsWith("2027-03-02T08:1");
    }

    /** The day of a consent proves something only for the address that was there. */
    @Test
    void endsAConsentWithTheAddressItWasGivenFor() {
        clock.moveTo(Instant.parse("2027-03-02T08:00:00Z"));
        Session owner = shops.registerOwner();
        String path = "/customers/" + shops.addCustomer(owner, "Ana Pop");
        clock.moveTo(Instant.parse("2027-03-02T08:10:00Z"));

        JsonNode sameNumber = put(owner, path, with(customerChange(0), "phone", "+40 700 000 102"));
        assertThat(sameNumber.get("smsConsentAt").stringValue()).startsWith("2027-03-02T08:0");

        // Said again in the same request, so it was given for the new ones.
        JsonNode again =
                put(owner, path, with(with(customerChange(1), "phone", "0711 000 102"), "email", "ana@alta.test"));
        assertThat(again.get("smsConsentAt").stringValue()).startsWith("2027-03-02T08:1");
        assertThat(again.get("emailConsentAt").stringValue()).startsWith("2027-03-02T08:1");

        JsonNode without = put(
                owner,
                path,
                with(
                        with(with(customerChange(2), "phone", "0711 000 102"), "email", "ana@noua.test"),
                        "emailConsent",
                        false));
        assertThat(without.has("emailConsentAt")).isFalse();
        assertThat(without.get("smsConsentAt").stringValue())
                .isEqualTo(again.get("smsConsentAt").stringValue());
    }

    /** A letter with a mark comes after the whole of the plain one, and not among its names. */
    @Test
    void sortsNamesLikeARomanianDictionary() {
        Session owner = shops.registerOwner();
        List<String> inOrder =
                List.of("Azur", "Ăsta", "Barbu", "Iuga", "Înger", "Jean", "Szabo", "Șerban", "Tzara", "Țepeș");
        List.of(9, 0, 7, 4, 2, 1, 8, 3, 6, 5).forEach(i -> shops.addCustomer(owner, inOrder.get(i)));

        assertThat(names(owner, "")).isEqualTo(inOrder);
        assertThat(names(owner, "?direction=DESC")).isEqualTo(inOrder.reversed());
    }

    private JsonNode put(Session caller, String path, Map<String, Object> body) {
        return api.put(path).as(caller).json(body).send().expect(200).json();
    }

    private List<String> names(Session caller, String query) {
        return api.get("/customers" + query).as(caller).send().expect(200).items("name");
    }
}
