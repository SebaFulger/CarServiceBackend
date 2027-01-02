package com.carservice.appointment;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Fifty people want the same hour of one mechanic at the same moment, and one gets it (ADR 0026). Again and again, because a
 * gap of some milliseconds shows only now and then: {@code -Dcarservice.booking.hours=100} is the check of Phase 5.
 */
@IntegrationTest
class DoubleBookingIT {

    private static final int PEOPLE = 50;
    private static final int HOURS = Integer.getInteger("carservice.booking.hours", 3);

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private List<Session> team;
    private UUID car;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        team = List.of(owner, shops.addColleague(owner, "MECHANIC"), shops.addColleague(owner, "OWNER"));
        car = shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop"));
    }

    @Test
    void givesAnHourToOneOfFiftyWhoBookIt() {
        for (int hour = 0; hour < HOURS; hour++) {
            Map<String, Object> wanted = visitIn(hour);

            List<ApiResponse> answers = atOnce(person -> () ->
                    api.post("/appointments").as(someone(person)).json(wanted).send());

            assertOneOf(answers, 201);
        }

        assertBusyWithoutOverlap(HOURS);
    }

    @Test
    void givesAnHourToOneOfFiftyWhoMoveSomethingThere() {
        for (int hour = 0; hour < HOURS; hour++) {
            List<UUID> others = addFiftyWithoutAMechanic();
            Map<String, Object> wanted = visitIn(hour);
            wanted.put("version", 0);

            List<ApiResponse> answers = atOnce(person -> () -> api.put("/appointments/" + others.get(person))
                    .as(someone(person))
                    .json(wanted)
                    .send());

            assertOneOf(answers, 200);
        }

        assertBusyWithoutOverlap(HOURS);
    }

    /** One of them is the owner who gives the mechanic a day off. */
    @Test
    void givesADayEitherToWhoeverBooksItOrToTheMechanic() {
        for (int hour = 0; hour < HOURS; hour++) {
            Map<String, Object> wanted = visitIn(hour);
            // In the middle, or it would be the first or the last each time.
            int away = PEOPLE / 2;
            Map<String, Object> dayOff =
                    Map.of("mechanicId", owner.userId(), "fromDay", wanted.get("day"), "toDay", wanted.get("day"));

            List<ApiResponse> answers = atOnce(person -> () -> person == away
                    ? api.post("/time-off").as(owner).json(dayOff).send()
                    : api.post("/appointments").as(someone(person)).json(wanted).send());

            ApiResponse ofTheOwner = answers.get(away);
            if (ofTheOwner.status() != 201) {
                ofTheOwner.expectError(409, "MECHANIC_BUSY", "fromDay TAKEN");
            }
            List<ApiResponse> ofTheOthers = new ArrayList<>(answers);
            ofTheOthers.remove(away);
            assertThat(answers).filteredOn(answer -> answer.status() == 201).hasSize(1);
            assertThat(ofTheOthers)
                    .filteredOn(answer -> answer.status() != 201)
                    .allSatisfy(answer -> answer.expectError(409, "MECHANIC_BUSY", "startTime TAKEN"));
        }

        assertBusyWithoutOverlap(HOURS);
    }

    private static List<ApiResponse> atOnce(IntFunction<Supplier<ApiResponse>> request) {
        return Race.between(IntStream.range(0, PEOPLE).mapToObj(request).toList());
    }

    private static void assertOneOf(List<ApiResponse> answers, int success) {
        assertThat(answers).hasSize(PEOPLE);
        assertThat(answers).filteredOn(answer -> answer.status() == success).hasSize(1);
        assertThat(answers)
                .filteredOn(answer -> answer.status() != success)
                .allSatisfy(answer -> answer.expectError(409, "MECHANIC_BUSY", "startTime TAKEN"));
    }

    private void assertBusyWithoutOverlap(int rows) {
        assertThat(jdbc.sql("SELECT count(*) FROM appointments WHERE shop_id = ? AND mechanic_id = ?")
                        .params(owner.shopId(), owner.userId())
                        .query(Integer.class)
                        .single())
                .isEqualTo(rows);
        assertThat(jdbc.sql("""
                                SELECT count(*) FROM appointments a JOIN appointments b
                                    ON b.shop_id = a.shop_id AND b.mechanic_id = a.mechanic_id AND b.id > a.id
                                       AND b.starts_at < a.ends_at AND b.ends_at > a.starts_at
                                 WHERE a.shop_id = ?""").param(owner.shopId()).query(Integer.class).single())
                .isZero();
    }

    private Session someone(int person) {
        return team.get(person % team.size());
    }

    /** Another day each time, so that a day off can be one of the answers. */
    private Map<String, Object> visitIn(int hour) {
        LocalTime start = LocalTime.of(8, 0).plusHours(hour % 9);
        return new HashMap<>(Map.of(
                "day",
                LocalDate.now().plusDays(1L + hour).toString(),
                "startTime",
                start.toString(),
                "endTime",
                start.plusHours(1).toString(),
                "status",
                "CONFIRMED",
                "mechanicId",
                owner.userId(),
                "vehicleId",
                car));
    }

    private List<UUID> addFiftyWithoutAMechanic() {
        return jdbc.sql("""
                        INSERT INTO appointments (id, shop_id, kind, status, contact_name, starts_at, ends_at, version,
                                                  created_at, updated_at)
                        SELECT gen_random_uuid(), ?, 'VISIT', 'CONFIRMED', 'Ion Popescu', now(), now() + interval '1 hour', 0,
                               now(), now()
                          FROM generate_series(1, ?) RETURNING id""").params(owner.shopId(), PEOPLE).query(UUID.class).list();
    }
}
