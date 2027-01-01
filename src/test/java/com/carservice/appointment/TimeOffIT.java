package com.carservice.appointment;

import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** Days off, which refuse, and days on which the shop is closed, which only show (ADR 0026). It is 10 January 2027. */
@IntegrationTest
class TimeOffIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private Session vlad;

    @BeforeEach
    void openAShopWithAMechanic() {
        clock.moveTo(Instant.parse("2027-01-10T08:00:00Z"));
        owner = shops.registerOwner();
        vlad = shops.addColleague(owner, "MECHANIC", "Vlad Câmpean");
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void keepsAMechanicFromBeingBookedOnAnyOfItsDays() {
        ApiResponse away = take(vlad, "2027-01-12", "2027-01-13", "Concediu").expect(201);

        assertThat(away.text()).isEqualTo("""
                {"id":"%s","mechanic":{"id":"%s","fullName":"Vlad Câmpean"},"fromDay":"2027-01-12",\
                "toDay":"2027-01-13","notes":"Concediu"}""".formatted(away.id(), vlad.userId()));
        book(vlad, "2027-01-12", "00:00", "00:30").expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
        book(vlad, "2027-01-13", "23:30", "23:59").expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
        book(vlad, "2027-01-11", "23:00", "23:59").expect(201);
        book(vlad, "2027-01-14", "00:00", "00:30").expect(201);
        book(owner, "2027-01-12", "10:00", "11:00").expect(201);
        book(null, "2027-01-12", "10:00", "11:00").expect(201);
    }

    @Test
    void isRefusedUntilTheAppointmentsAreMoved() {
        UUID visit = book(vlad, "2027-01-13", "16:00", "17:00").expect(201).id();

        take(vlad, "2027-01-12", "2027-01-13", null).expectError(409, "MECHANIC_BUSY", "fromDay TAKEN");
        take(vlad, "2027-01-13", "2027-01-13", null).expectError(409, "MECHANIC_BUSY", "fromDay TAKEN");
        take(vlad, "2027-01-12", "2027-01-12", null).expect(201);
        take(vlad, "2027-01-11", "2027-01-12", null).expectError(409, "MECHANIC_BUSY", "fromDay TAKEN");

        api.put("/appointments/" + visit)
                .as(owner)
                .json(with(visit(owner, "2027-01-13", "16:00", "17:00"), "version", 0))
                .send()
                .expect(200);
        take(vlad, "2027-01-13", "2027-01-13", null).expect(201);
    }

    @Test
    void refusesNothingWhenTheWholeShopIsClosed() {
        book(vlad, "2027-01-12", "10:00", "11:00").expect(201);

        ApiResponse closed = take(null, "2027-01-12", "2027-01-12", null).expect(201);
        take(null, "2027-01-12", "2027-01-20", null).expect(201);

        assertThat(closed.json().has("mechanic")).isFalse();
        book(vlad, "2027-01-12", "11:00", "12:00").expect(201);
    }

    @Test
    void canBeTakenBackOnce() {
        String away = "/time-off/"
                + take(vlad, "2027-01-12", "2027-01-12", null).expect(201).id();

        api.delete(away).as(owner).send().expect(204);

        api.delete(away).as(owner).send().expectError(404, "TIME_OFF_NOT_FOUND");
        book(vlad, "2027-01-12", "10:00", "11:00").expect(201);
    }

    /** They share a table, and nothing else. */
    @Test
    void isNoAppointmentAndAnAppointmentIsNoTimeOff() {
        UUID away = take(vlad, "2027-01-12", "2027-01-12", null).expect(201).id();
        UUID visit = book(vlad, "2027-01-13", "10:00", "11:00").expect(201).id();

        api.get("/appointments/" + away).as(owner).send().expectError(404, "APPOINTMENT_NOT_FOUND");
        api.put("/appointments/" + away)
                .as(owner)
                .json(with(visit(vlad, "2027-01-12", "10:00", "11:00"), "version", 0))
                .send()
                .expectError(404, "APPOINTMENT_NOT_FOUND");
        api.delete("/time-off/" + visit).as(owner).send().expectError(404, "TIME_OFF_NOT_FOUND");
    }

    @Test
    void lastsSixtyDaysAtMostAndDoesNotEndBeforeToday() {
        take(vlad, "2027-02-01", "2027-04-02", null).expectError(400, "VALIDATION_FAILED", "toDay OUT_OF_RANGE");
        take(vlad, "2027-02-01", "2027-04-01", null).expect(201);
        take(vlad, "2027-01-12", "2027-01-11", null).expectError(400, "VALIDATION_FAILED", "toDay OUT_OF_RANGE");
        take(vlad, "2027-01-05", "2027-01-09", null).expectError(400, "VALIDATION_FAILED", "toDay OUT_OF_RANGE");
        // Ill since Tuesday, and noted on Sunday.
        take(vlad, "2027-01-05", "2027-01-10", null).expect(201);
    }

    @Test
    void lastsTwentyFiveHoursOnTheDayTheClocksGoBack() {
        UUID away = take(vlad, "2027-10-31", "2027-10-31", null).expect(201).id();

        assertThat(jdbc.sql("SELECT extract(epoch FROM ends_at - starts_at) / 3600 FROM appointments WHERE id = ?")
                        .param(away)
                        .query(Integer.class)
                        .single())
                .isEqualTo(25);
        assertThat(shownIn("from=2027-10-31&to=2027-10-31")).containsExactly(away);
        assertThat(shownIn("from=2027-11-01&to=2027-11-01")).isEmpty();
    }

    /** The first one began 59 days before, which is as long as it can be. */
    @Test
    void isShownOnEveryDayItReachesInto() {
        UUID longest = take(vlad, "2027-02-01", "2027-04-01", null).expect(201).id();
        UUID closed = take(null, "2027-03-31", "2027-04-02", null).expect(201).id();
        UUID mine = take(owner, "2027-04-01", "2027-04-01", null).expect(201).id();
        UUID stranger = book(null, "2027-04-01", "10:00", "11:00").expect(201).id();

        assertThat(shownIn("from=2027-04-01&to=2027-04-01")).containsExactly(longest, closed, mine);
        assertThat(shownIn("from=2027-04-02&to=2027-04-30")).containsExactly(closed);
        assertThat(shownIn("from=2027-01-31&to=2027-01-31")).isEmpty();
        assertThat(shownIn("from=2027-04-01&to=2027-04-01&mechanicId=" + vlad.userId()))
                .containsExactly(longest, closed);
        // The filter for the vehicle is about appointments.
        assertThat(shownIn("from=2027-04-01&to=2027-04-01&vehicleId=" + UUID.randomUUID()))
                .containsExactly(longest, closed, mine)
                .doesNotContain(stranger);
    }

    private ApiResponse take(Session mechanic, String from, String to, String notes) {
        Map<String, Object> days = new HashMap<>(Map.of("fromDay", from, "toDay", to));
        days.put("mechanicId", mechanic == null ? null : mechanic.userId());
        days.put("notes", notes);
        return api.post("/time-off").as(owner).json(days).send();
    }

    private static Map<String, Object> visit(Session mechanic, String day, String start, String end) {
        Map<String, Object> visit = new HashMap<>(Map.of(
                "day", day, "startTime", start, "endTime", end, "status", "CONFIRMED", "contactName", "Ion Popescu"));
        visit.put("mechanicId", mechanic == null ? null : mechanic.userId());
        return visit;
    }

    private ApiResponse book(Session mechanic, String day, String start, String end) {
        return api.post("/appointments")
                .as(owner)
                .json(visit(mechanic, day, start, end))
                .send();
    }

    private List<UUID> shownIn(String query) {
        JsonNode shown = api.get("/appointments?" + query)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("timeOff");
        return StreamSupport.stream(shown.spliterator(), false)
                .map(away -> UUID.fromString(away.get("id").stringValue()))
                .toList();
    }
}
