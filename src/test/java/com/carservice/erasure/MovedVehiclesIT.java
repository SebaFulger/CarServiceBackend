package com.carservice.erasure;

import static com.carservice.support.Bodies.erasure;
import static com.carservice.support.Bodies.ownerChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Mailbox;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** An erasure takes all vehicles of a customer, so one that others gave them just before must not come free. */
@IntegrationTest
class MovedVehiclesIT {

    private static final int DAY = 86_400;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RowQueue queue;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private UUID customer;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        customer = shops.addCustomer(owner, "Ana Pop");
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @ParameterizedTest
    @ValueSource(strings = {"TRANSFER", "CORRECTION"})
    void refusesToEraseTheVehiclesOfTwelveCustomersWithAThirteenth(String mode) {
        for (UUID car : addCarsOfOthers(12)) {
            shops.addWork(owner, car);
            give(car, customer, mode);
        }

        assertTooManyMoved();
    }

    @Test
    void seesThroughADetour() {
        UUID between = shops.addCustomer(owner, "Dan Rus");
        for (UUID car : addCarsOfOthers(4)) {
            give(car, between, "TRANSFER");
            give(car, customer, "TRANSFER");
        }

        assertTooManyMoved();
    }

    /** They go with the customer, although the shop no longer sees them. */
    @Test
    void seesVehiclesThatWereDeletedInBetween() {
        for (UUID car : addCarsOfOthers(5)) {
            give(car, customer, "TRANSFER");
            api.delete("/vehicles/" + car).as(owner).send().expect(204);
        }

        assertTooManyMoved();
    }

    @Test
    void refusesToEraseManyVehiclesThatHadNobody() {
        for (int i = 0; i < 12; i++) {
            give(shops.addVehicle(owner), customer, "CORRECTION");
        }

        assertTooManyMoved();
    }

    @Test
    void countsTheVehiclesOfFourOthersForTheWholeDay() {
        addCarsOfOthers(4).forEach(car -> give(car, customer, "TRANSFER"));
        UUID next = shops.addCustomer(owner, "Dan Rus");
        assertThat(preview(customer).has("refusal")).isFalse();
        assertThat(preview(next).has("refusal")).isFalse();

        erase(customer).expect(204);

        assertThat(preview(next).get("refusal").stringValue()).isEqualTo("DAILY_LIMIT");
        ApiResponse refused = erase(next).expectError(429, "RATE_LIMITED");
        assertThat(retryAfter(refused)).isBetween(DAY - 100, DAY);
        clock.advance(Duration.ofDays(1));
        owner = shops.signIn(owner.email(), owner.password());
        erase(next).expect(204);
    }

    @Test
    void refusesTheVehiclesOfFiveOthersUntilThirtyDaysAreOver() {
        addCarsOfOthers(5).forEach(car -> give(car, customer, "TRANSFER"));
        assertTooManyMoved();

        clock.advance(Duration.ofDays(30));
        owner = shops.signIn(owner.email(), owner.password());

        assertThat(preview(customer).has("refusal")).isFalse();
        erase(customer).expect(204);
    }

    /** Somebody was written down twice. */
    @Test
    void erasesACustomerWhoWasJoinedWithTheirDuplicate() {
        UUID duplicate = shops.addCustomer(owner, "Ana Pop");
        shops.addVehicle(owner, customer);
        List<UUID> cars = Stream.generate(() -> shops.addVehicle(owner, duplicate))
                .limit(10)
                .toList();
        cars.forEach(car -> give(car, customer, "CORRECTION"));

        erase(customer).expect(204);
        // It counted as two, however many vehicles there were.
        for (int i = 0; i < 3; i++) {
            shops.eraseCustomer(owner, shops.addCustomer(owner, "Dan Rus"));
        }
        erase(shops.addCustomer(owner, "Dan Rus")).expectError(429, "RATE_LIMITED");
    }

    @Test
    void erasesACompanyWithManyVehiclesOfItsOwn() {
        IntStream.range(0, 40).forEach(i -> shops.addVehicle(owner, customer));

        assertThat(preview(customer).get("vehicles").intValue()).isEqualTo(40);
        erase(customer).expect(204);
    }

    @Test
    void doesNotCountVehiclesThatWereGivenBack() {
        for (int i = 0; i < 6; i++) {
            UUID other = shops.addCustomer(owner, "Dan Rus");
            UUID car = shops.addVehicle(owner, other);
            give(car, customer, "TRANSFER");
            give(car, other, "CORRECTION");
        }

        erase(customer).expect(204);

        assertThat(countCars()).isEqualTo(6);
    }

    /** Both orders. Whatever is on its way when the erasure begins is counted, or stays where it was. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void countsVehiclesThatArriveAtTheSameMoment(boolean vehiclesFirst) {
        List<Supplier<ApiResponse>> requests = new ArrayList<>();
        for (UUID car : addCarsOfOthers(5)) {
            requests.add(() -> tryToGive(car, customer, "TRANSFER"));
        }
        requests.add(vehiclesFirst ? requests.size() : 0, () -> erase(customer));

        List<ApiResponse> answers = queue.at("customers", customer, requests);

        if (vehiclesFirst) {
            answers.getLast().expectError(429, "RATE_LIMITED");
            answers.subList(0, 5).forEach(answer -> answer.expect(200));
        } else {
            answers.getFirst().expect(204);
            answers.subList(1, 6).forEach(answer -> answer.expectError(404, "CUSTOMER_NOT_FOUND"));
        }
        assertThat(countCars()).isEqualTo(5);
    }

    private void assertTooManyMoved() {
        List<String> before = rows.of(owner.shopId());

        assertThat(preview(customer).get("refusal").stringValue()).isEqualTo("VEHICLES_MOVED");
        ApiResponse refused = erase(customer).expectError(429, "RATE_LIMITED");

        assertThat(retryAfter(refused)).isBetween(29 * DAY, 30 * DAY);
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        assertThat(mailbox.unopened(owner.email())).isEmpty();
    }

    /** Each of a customer of its own. */
    private List<UUID> addCarsOfOthers(int number) {
        return Stream.generate(() -> shops.addVehicle(owner, shops.addCustomer(owner, "Dan Rus")))
                .limit(number)
                .toList();
    }

    private void give(UUID car, UUID to, String mode) {
        tryToGive(car, to, mode).expect(200);
    }

    private ApiResponse tryToGive(UUID car, UUID to, String mode) {
        int version = api.get("/vehicles/" + car)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("version")
                .intValue();
        return api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(to, mode, version))
                .send();
    }

    private JsonNode preview(UUID person) {
        return api.get("/customers/" + person + "/erasure")
                .as(owner)
                .send()
                .expect(200)
                .json();
    }

    private ApiResponse erase(UUID person) {
        return api.post("/customers/" + person + "/erasure")
                .as(owner)
                .json(erasure(owner.password()))
                .send();
    }

    private static int retryAfter(ApiResponse refused) {
        return Integer.parseInt(refused.header("Retry-After"));
    }

    private long countCars() {
        return jdbc.sql("SELECT count(*) FROM vehicles WHERE shop_id = ?")
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }
}
