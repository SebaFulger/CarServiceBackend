package com.carservice.appointment;

import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;
import java.util.stream.StreamSupport;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** The calendar (ADR 0026). It is Sunday, 10 January 2027, 10:00 in Bucharest. */
@IntegrationTest
class AppointmentIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private ShopRows rows;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private EntityManagerFactory database;

    private Session owner;
    private Session vlad;
    private UUID ana;
    private UUID car;

    @BeforeEach
    void openAShopWithAMechanicAndACustomer() {
        clock.moveTo(Instant.parse("2027-01-10T08:00:00Z"));
        owner = shops.registerOwner();
        vlad = shops.addColleague(owner, "MECHANIC", "Vlad Câmpean");
        ana = shops.addCustomer(owner, "Ana Pop");
        car = shops.addVehicle(owner, ana);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void keepsWhatWasBookedOnTheClockOfTheShop() {
        String plate = api.get("/vehicles/" + car)
                .as(owner)
                .send()
                .json()
                .get("licensePlate")
                .stringValue();

        ApiResponse booked = book(visit("2027-01-12", "10:00", "11:30", vlad, car, "notes", "Schimb ulei"))
                .expect(201);

        String now = booked.json().get("createdAt").stringValue();
        assertThat(now).startsWith("2027-01-10T08:0");
        assertThat(booked.text()).isEqualTo("""
                {"id":"%s","day":"2027-01-12","startTime":"10:00","endTime":"11:30","status":"CONFIRMED",\
                "mechanic":{"id":"%s","fullName":"Vlad Câmpean"},\
                "vehicle":{"id":"%s","licensePlate":"%s","brand":"Dacia","model":"Logan"},\
                "customer":{"id":"%s","name":"Ana Pop","phone":"0700 000 102"},"notes":"Schimb ulei",\
                "createdAt":"%s","updatedAt":"%s","version":0}""".formatted(booked.id(), vlad.userId(), car, plate, ana, now, now));
        assertThat(get(booked.id())).isEqualTo(booked.json());
        assertThat(timesOf(booked.id())).isEqualTo("2027-01-12 08:00 to 2027-01-12 09:30");
    }

    @Test
    void letsOneBeginWhenTheOtherEnds() {
        book(visit("2027-01-12", "10:00", "11:00", vlad, car)).expect(201);

        book(visit("2027-01-12", "11:00", "12:00", vlad, car)).expect(201);
        book(visit("2027-01-12", "09:00", "10:00", vlad, car)).expect(201);

        for (String[] times : List.of(
                new String[] {"10:00", "11:00"},
                new String[] {"10:59", "11:30"},
                new String[] {"08:00", "09:01"},
                new String[] {"08:00", "17:00"},
                new String[] {"10:15", "10:30"})) {
            book(visit("2027-01-12", times[0], times[1], vlad, car))
                    .expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
        }
        book(visit("2027-01-12", "10:00", "11:00", owner, car)).expect(201);
        book(visit("2027-01-13", "10:00", "11:00", vlad, car)).expect(201);
    }

    /** Whatever forgets the service still has to pass this. */
    @Test
    void isHeldTogetherByTheDatabaseAlone() {
        UUID first = book(visit("2027-01-12", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();

        String again = """
                INSERT INTO appointments (id, shop_id, kind, status, mechanic_id, vehicle_id, starts_at, ends_at, version,
                                          created_at, updated_at)
                SELECT gen_random_uuid(), shop_id, ?, 'CONFIRMED', mechanic_id, CASE ? WHEN 'VISIT' THEN vehicle_id END,
                       starts_at + interval '59 minutes', ends_at + interval '59 minutes', 0, now(), now()
                  FROM appointments WHERE id = ?""";
        for (String kind : List.of("VISIT", "TIME_OFF")) {
            assertThatThrownBy(() -> jdbc.sql(again).params(kind, kind, first).update())
                    .hasMessageContaining("ex_appointments_mechanic");
        }
    }

    @ParameterizedTest
    @CsvSource({"status, CANCELLED", "status, DONE", "status, NO_SHOW", "status, REQUESTED", "startTime, 08:00"})
    void freesTheHour(String field, String value) {
        Map<String, Object> taken = visit("2027-01-12", "10:00", "11:00", vlad, car);
        UUID first = book(taken).expect(201).id();
        book(taken).expectError(409, "MECHANIC_BUSY", "startTime TAKEN");

        Map<String, Object> changed = with(taken, field, value);
        change(first, 0, field.equals("startTime") ? with(changed, "endTime", "09:00") : changed)
                .expect(200);

        book(taken).expect(201);
    }

    @Test
    void freesTheHourOfAMechanicWhoGivesItAway() {
        Map<String, Object> taken = visit("2027-01-12", "10:00", "11:00", vlad, car);
        UUID first = book(taken).expect(201).id();

        change(first, 0, with(taken, "mechanicId", owner.userId())).expect(200);
        UUID second = book(taken).expect(201).id();
        change(second, 0, with(taken, "mechanicId", null)).expect(200);
        book(taken).expect(201);

        change(first, 1, taken).expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
        assertThat(get(first).get("mechanic").get("id").stringValue())
                .isEqualTo(owner.userId().toString());
    }

    @Test
    void promisesAnHourToOnlyOneOfTwoWhoHaveAskedForIt() {
        Map<String, Object> asked = with(visit("2027-01-12", "10:00", "11:00", vlad, car), "status", "REQUESTED");
        UUID first = book(asked).expect(201).id();
        UUID second = book(asked).expect(201).id();

        change(first, 0, with(asked, "status", "CONFIRMED")).expect(200);

        List<String> before = rows.of(owner.shopId());
        change(second, 0, with(asked, "status", "CONFIRMED")).expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
        change(second, 0, with(asked, "status", "IN_SHOP")).expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        change(second, 0, with(asked, "status", "CANCELLED")).expect(200);
    }

    /** The clocks go forward in the night between the two days. */
    @Test
    void showsTenOClockOnBothSidesOfTheNightInSpring() {
        UUID before = book(visit("2027-03-27", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();
        UUID after = book(visit("2027-03-28", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();

        assertThat(timesOf(before)).isEqualTo("2027-03-27 08:00 to 2027-03-27 09:00");
        assertThat(timesOf(after)).isEqualTo("2027-03-28 07:00 to 2027-03-28 08:00");
        assertThat(calendar("2027-03-27", "2027-03-28").get("appointments"))
                .extracting(shown -> shown.get("day").stringValue() + " "
                        + shown.get("startTime").stringValue() + " to "
                        + shown.get("endTime").stringValue())
                .containsExactly("2027-03-27 10:00 to 11:00", "2027-03-28 10:00 to 11:00");
        assertThat(calendar("2027-03-28", "2027-03-28").get("appointments")).hasSize(1);
    }

    @Test
    void refusesATimeThatTheClockSkips() {
        book(visit("2027-03-28", "03:30", "05:00", vlad, car))
                .expectError(400, "VALIDATION_FAILED", "startTime OUT_OF_RANGE");
        book(visit("2027-03-28", "02:30", "03:59", vlad, car))
                .expectError(400, "VALIDATION_FAILED", "endTime OUT_OF_RANGE");

        UUID night = book(visit("2027-03-28", "02:59", "04:00", vlad, car))
                .expect(201)
                .id();
        assertThat(timesOf(night)).isEqualTo("2027-03-28 00:59 to 2027-03-28 01:00");
        change(night, 0, visit("2027-03-28", "03:00", "04:00", vlad, car))
                .expectError(400, "VALIDATION_FAILED", "startTime OUT_OF_RANGE");
    }

    @Test
    void takesTheFirstOfAnHourThatComesTwice() {
        UUID night = book(visit("2027-10-31", "03:30", "04:30", vlad, car))
                .expect(201)
                .id();

        assertThat(timesOf(night)).isEqualTo("2027-10-31 00:30 to 2027-10-31 02:30");
        assertThat(get(night).get("startTime").stringValue()).isEqualTo("03:30");
    }

    @Test
    void takesDaysFromTodayToTwoYearsAhead() {
        // Half past midnight on the 12th in the shop, and still the 11th in UTC.
        clock.moveTo(Instant.parse("2027-01-11T22:30:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        book(visit("2027-01-12", "00:00", "00:15", vlad, car)).expect(201);
        book(visit("2029-01-12", "10:00", "11:00", vlad, car)).expect(201);

        for (String day : List.of("2027-01-11", "2029-01-13")) {
            book(visit(day, "10:00", "11:00", vlad, car)).expectError(400, "VALIDATION_FAILED", "day OUT_OF_RANGE");
        }
        for (String end : List.of("10:00", "09:59")) {
            book(visit("2027-01-12", "10:00", end, vlad, car))
                    .expectError(400, "VALIDATION_FAILED", "endTime OUT_OF_RANGE");
        }
    }

    /** People close the appointments of yesterday in the morning. */
    @Test
    void closesAnAppointmentOfADayThatIsOver() {
        Map<String, Object> monday = visit("2027-01-11", "10:00", "11:00", vlad, car);
        UUID visit = book(monday).expect(201).id();
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());

        change(visit, 0, with(monday, "status", "DONE")).expect(200);

        change(visit, 1, with(monday, "day", "2027-01-10")).expectError(400, "VALIDATION_FAILED", "day OUT_OF_RANGE");
        change(visit, 1, with(monday, "day", "2027-01-13")).expect(200);
    }

    @Test
    void asksForANameIfNobodyKnowsTheCar() {
        Map<String, Object> stranger = visit("2027-01-12", "10:00", "11:00", null, null);
        book(stranger).expectError(400, "VALIDATION_FAILED", "contactName REQUIRED");
        book(with(stranger, "contactPhone", "0744 123 456"))
                .expectError(400, "VALIDATION_FAILED", "contactName REQUIRED");

        JsonNode booked = book(with(with(stranger, "contactPhone", "0744 123 456"), "contactName", "Ion Popescu"))
                .expect(201)
                .json();

        assertThat(booked.get("contactName").stringValue()).isEqualTo("Ion Popescu");
        assertThat(booked.get("contactPhone").stringValue()).isEqualTo("0744 123 456");
        assertThat(booked.has("vehicle") || booked.has("customer") || booked.has("mechanic"))
                .isFalse();
    }

    @Test
    void needsNoNameNextToACustomer() {
        Map<String, Object> stranger = with(visit("2027-01-12", "10:00", "11:00", null, null), "contactName", "Ion");
        UUID visit = book(stranger).expect(201).id();
        UUID nobodysCar = shops.addVehicle(owner);

        JsonNode withoutCustomer = change(visit, 0, with(stranger, "vehicleId", nobodysCar))
                .expect(200)
                .json();
        assertThat(withoutCustomer.get("contactName").stringValue()).isEqualTo("Ion");

        JsonNode known =
                change(visit, 1, with(stranger, "vehicleId", car)).expect(200).json();
        assertThat(known.get("customer").get("name").stringValue()).isEqualTo("Ana Pop");
        assertThat(known.has("contactName")).isFalse();
        assertThat(book(with(stranger, "vehicleId", car)).expect(201).json().has("contactName"))
                .isFalse();

        JsonNode strangerAgain = change(visit, 2, stranger).expect(200).json();
        assertThat(strangerAgain.get("contactName").stringValue()).isEqualTo("Ion");
        assertThat(strangerAgain.has("vehicle") || strangerAgain.has("customer"))
                .isFalse();
    }

    @Test
    void staysWithWhoeverMadeItWhenTheVehicleIsSold() {
        Map<String, Object> booked = visit("2027-01-12", "10:00", "11:00", vlad, car);
        UUID visit = book(booked).expect(201).id();
        UUID dan = shops.addCustomer(owner, "Dan Rus");

        giveTo(dan, "TRANSFER");

        assertThat(customerOf(visit)).isEqualTo("Ana Pop");
        change(visit, 0, with(booked, "notes", "Sună înainte")).expect(200);
        assertThat(customerOf(visit)).isEqualTo("Ana Pop");
        UUID next = book(visit("2027-01-13", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();
        assertThat(customerOf(next)).isEqualTo("Dan Rus");
        change(visit, 1, with(booked, "vehicleId", shops.addVehicle(owner, dan)))
                .expect(200);
        assertThat(customerOf(visit)).isEqualTo("Dan Rus");
    }

    /** They were never hers, so they must neither show her nor go when she is erased. */
    @Test
    void namesTheRightCustomerAfterACorrection() {
        UUID visit = book(visit("2027-01-12", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();

        giveTo(shops.addCustomer(owner, "Dan Rus"), "CORRECTION");

        assertThat(customerOf(visit)).isEqualTo("Dan Rus");
        assertThat(get(visit).get("version").intValue()).isEqualTo(1);
        shops.eraseCustomer(owner, ana);
        assertThat(customerOf(visit)).isEqualTo("Dan Rus");
    }

    @Test
    void getsTheFirstCustomerOfItsVehicle() {
        car = shops.addVehicle(owner);
        UUID visit = book(visit("2027-01-12", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();
        assertThat(get(visit).has("customer")).isFalse();

        giveTo(ana, "TRANSFER");

        assertThat(customerOf(visit)).isEqualTo("Ana Pop");
    }

    @Test
    void goesWithItsVehicleAndFreesTheHour() {
        Map<String, Object> booked = visit("2027-01-12", "10:00", "11:00", vlad, car);
        UUID visit = book(booked).expect(201).id();

        api.delete("/vehicles/" + car).as(owner).send().expect(204);

        api.get("/appointments/" + visit).as(owner).send().expectError(404, "APPOINTMENT_NOT_FOUND");
        change(visit, 0, booked).expectError(404, "APPOINTMENT_NOT_FOUND");
        assertThat(calendar("2027-01-12", "2027-01-12").get("appointments")).isEmpty();
        book(with(booked, "vehicleId", shops.addVehicle(owner))).expect(201);
        book(booked).expectError(404, "VEHICLE_NOT_FOUND");
    }

    /** It was kept only because the vehicle had no customer. */
    @Test
    void forgetsTheNameOfSomebodyWhoseVehicleIsDeleted() {
        Map<String, Object> stranger = with(visit("2027-01-12", "10:00", "11:00", null, null), "contactName", "Ion");
        UUID visit = book(stranger).expect(201).id();
        UUID nobodysCar = shops.addVehicle(owner);
        change(visit, 0, with(stranger, "vehicleId", nobodysCar)).expect(200);

        api.delete("/vehicles/" + nobodysCar).as(owner).send().expect(204);

        assertThat(rows.of(owner.shopId()).stream().filter(row -> row.startsWith("appointments ")))
                .singleElement()
                .satisfies(row ->
                        assertThat(row).contains("\"contact_name\": null").doesNotContain("Ion"));
    }

    /** The calendar has no column for the others. */
    @ParameterizedTest
    @ValueSource(strings = {"READ_ONLY", "removed", "deactivated"})
    void booksOnlyThoseWhoWorkOnVehicles(String who) {
        Session colleague = shops.addColleague(owner, who.equals("READ_ONLY") ? who : "MECHANIC");
        if (who.equals("removed")) {
            api.delete("/users/" + colleague.userId()).as(owner).send().expect(204);
        } else if (who.equals("deactivated")) {
            deactivate(colleague).expect(200);
        }
        Map<String, Object> theirs = visit("2027-01-12", "10:00", "11:00", colleague, car);
        UUID open = book(with(theirs, "mechanicId", null)).expect(201).id();

        book(theirs).expectError(404, "USER_NOT_FOUND");
        change(open, 0, theirs).expectError(404, "USER_NOT_FOUND");
        api.post("/time-off")
                .as(owner)
                .json(Map.of("mechanicId", colleague.userId(), "fromDay", "2027-01-12", "toDay", "2027-01-12"))
                .send()
                .expectError(404, "USER_NOT_FOUND");
        assertThat(calendar("2027-01-12", "2027-01-12").get("mechanics"))
                .extracting(mechanic -> mechanic.get("id").stringValue())
                .containsExactlyInAnyOrder(
                        owner.userId().toString(), vlad.userId().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"removed", "deactivated", "left", "read-only"})
    void leavesTheFutureOfSomebodyWhoLosesAccessToTheOthers(String how) {
        Map<String, Object> monday = visit("2027-01-11", "10:00", "11:00", vlad, car);
        UUID yesterday = book(monday).expect(201).id();
        UUID tomorrow = book(visit("2027-01-13", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();
        UUID away = addTimeOff(vlad, "2027-01-14", "2027-01-15").expect(201).id();
        UUID closed = addTimeOff(null, "2027-01-14", "2027-01-15").expect(201).id();
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        vlad = shops.signIn(vlad.email(), vlad.password());

        switch (how) {
            case "removed" ->
                api.delete("/users/" + vlad.userId()).as(owner).send().expect(204);
            case "deactivated" -> deactivate(vlad).expect(200);
            case "read-only" -> {
                int version = api.get("/users/" + vlad.userId())
                        .as(owner)
                        .send()
                        .json()
                        .get("version")
                        .intValue();
                api.put("/users/" + vlad.userId())
                        .as(owner)
                        .json(with(colleagueChange(version), "role", "READ_ONLY"))
                        .send()
                        .expect(200);
                // They are still signed in, and can look.
                api.get("/appointments/" + tomorrow).as(vlad).send().expect(200);
            }
            default ->
                api.post("/users/me/deletion")
                        .as(vlad)
                        .json(Map.of("currentPassword", vlad.password()))
                        .send()
                        .expect(204);
        }

        assertThat(get(tomorrow).has("mechanic")).isFalse();
        assertThat(get(tomorrow).get("status").stringValue()).isEqualTo("CONFIRMED");
        assertThat(get(tomorrow).get("version").intValue()).isEqualTo(1);
        assertThat(get(yesterday).get("mechanic").get("id").stringValue())
                .isEqualTo(vlad.userId().toString());
        // It still says who it was, also after somebody has closed it.
        assertThat(change(yesterday, 0, with(monday, "status", "DONE"))
                        .expect(200)
                        .json()
                        .has("mechanic"))
                .isTrue();
        assertThat(calendar("2027-01-14", "2027-01-15").get("timeOff"))
                .extracting(shown -> shown.get("id").stringValue())
                .containsExactly(closed.toString());
        api.delete("/time-off/" + away).as(owner).send().expectError(404, "TIME_OFF_NOT_FOUND");
    }

    @Test
    void showsTheDaysThatWereAskedForInOrder() {
        UUID late = book(visit("2027-01-12", "23:00", "23:59", null, car))
                .expect(201)
                .id();
        UUID early = book(visit("2027-01-12", "00:00", "01:00", owner, car))
                .expect(201)
                .id();
        UUID noon = book(visit("2027-01-13", "12:00", "13:00", vlad, shops.addVehicle(owner)))
                .expect(201)
                .id();
        book(visit("2027-01-11", "23:00", "23:59", null, car)).expect(201);
        book(visit("2027-01-14", "00:00", "01:00", null, car)).expect(201);

        assertThat(shownIn("from=2027-01-12&to=2027-01-13")).containsExactly(early, late, noon);
        assertThat(shownIn("from=2027-01-12&to=2027-01-12")).containsExactly(early, late);
        assertThat(shownIn("from=2027-01-12&to=2027-01-13&vehicleId=" + car)).containsExactly(early, late);
        assertThat(shownIn("from=2027-01-12&to=2027-01-13&mechanicId=" + vlad.userId()))
                .containsExactly(noon);
        assertThat(shownIn("from=2027-01-12&to=2027-01-13&vehicleId=" + car + "&mechanicId=" + vlad.userId()))
                .isEmpty();
    }

    @Test
    void namesThoseWhoCanBeBookedInTheOrderOfTheAlphabet() {
        shops.addColleague(owner, "OWNER", "Țurcan Dan");
        shops.addColleague(owner, "MECHANIC", "Tudor Ion");
        shops.addColleague(owner, "READ_ONLY", "Ana Contabila");

        assertThat(calendar("2027-01-12", "2027-01-12").get("mechanics"))
                .extracting(mechanic -> mechanic.get("fullName").stringValue())
                .containsExactly("Ștefan Moldovan", "Tudor Ion", "Țurcan Dan", "Vlad Câmpean");
    }

    @Test
    void showsAYearAtMost() {
        calendar("2027-01-01", "2028-01-01");
        for (String wrong : List.of("from=2027-01-01&to=2028-01-02", "from=2027-01-02&to=2027-01-01")) {
            api.get("/appointments?" + wrong).as(owner).send().expectError(400, "VALIDATION_FAILED", "to OUT_OF_RANGE");
        }
        api.get("/appointments?to=2027-01-01").as(owner).send().expectError(400, "VALIDATION_FAILED", "from REQUIRED");
        api.get("/appointments?from=2027-01-01").as(owner).send().expectError(400, "VALIDATION_FAILED", "to REQUIRED");
        // Whatever the calendar of Java can say, the database can be asked.
        calendar("0000-01-01", "0000-01-01");
        calendar("9999-12-31", "9999-12-31");
    }

    @Test
    void showsAThousandAppointmentsAndSaysWhenThatIsNotAll() {
        addMany(1000);
        JsonNode all = calendar("2027-02-01", "2027-02-28");
        assertThat(all.get("complete").booleanValue()).isTrue();
        assertThat(all.get("appointments")).hasSize(1000);

        addMany(1);
        JsonNode cut = calendar("2027-02-01", "2027-02-28");
        assertThat(cut.get("complete").booleanValue()).isFalse();
        assertThat(cut.get("appointments")).hasSize(1000);
    }

    @Test
    void readsManyWithAsManyStatementsAsOne() {
        book(visit("2027-01-12", "10:00", "11:00", vlad, car)).expect(201);
        for (int hour = 10; hour < 16; hour++) {
            UUID another = shops.addVehicle(owner, shops.addCustomer(owner, "Dan Rus"));
            Session colleague = hour % 2 == 0 ? owner : vlad;
            book(visit("2027-01-13", hour + ":00", hour + ":30", colleague, another))
                    .expect(201);
        }

        assertThat(statementsOf("2027-01-13", 6)).isEqualTo(statementsOf("2027-01-12", 1));
    }

    @Test
    void booksOnceHoweverOftenItIsSent() {
        Map<String, Object> visit = visit("2027-01-12", "10:00", "11:00", vlad, car);
        String key = UUID.randomUUID().toString();

        List<ApiResponse> answers = Race.of(20, () -> bookWithKey(key, visit));

        UUID first = answers.getFirst().expect(201).id();
        assertThat(answers)
                .allSatisfy(answer -> assertThat(answer.expect(201).id()).isEqualTo(first));
        assertThat(shownIn("from=2027-01-12&to=2027-01-12")).containsExactly(first);
        // As it is by now, and not as it was.
        change(first, 0, with(visit, "status", "CANCELLED")).expect(200);
        assertThat(bookWithKey(key, visit).expect(201).json().get("status").stringValue())
                .isEqualTo("CANCELLED");
    }

    @Test
    void refusesAChangeOfAnOlderVersion() {
        Map<String, Object> visit = visit("2027-01-12", "10:00", "11:00", vlad, car);
        UUID id = book(visit).expect(201).id();
        change(id, 0, visit).expect(200);
        assertThat(get(id).get("version").intValue()).as("nothing has changed").isZero();

        change(id, 0, with(visit, "notes", "Vine mai târziu")).expect(200);

        change(id, 0, with(visit, "notes", "Vine mai devreme")).expectError(409, "STALE_VERSION");
        assertThat(get(id).get("notes").stringValue()).isEqualTo("Vine mai târziu");
    }

    @Test
    void logsWhoChangedWhatWithoutNames() {
        Map<String, Object> stranger = with(visit("2027-01-12", "10:00", "11:00", vlad, null), "contactName", "Ion");
        UUID visit = book(stranger).expect(201).id();
        change(visit, 0, with(with(stranger, "startTime", "09:30"), "contactName", "Ion Pop"))
                .expect(200);
        UUID away = addTimeOff(vlad, "2027-01-14", "2027-01-15").expect(201).id();
        api.delete("/time-off/" + away).as(owner).send().expect(204);

        assertThat(changesOf(visit)).containsExactly("""
                UPDATED [{"field":"startTime","before":"10:00","after":"09:30"},{"field":"contactName"}]""", """
                CREATED [{"field":"day","after":"2027-01-12"},{"field":"startTime","after":"10:00"},\
                {"field":"endTime","after":"11:00"},{"field":"status","after":"CONFIRMED"},\
                {"field":"mechanicId","after":"%s"},{"field":"contactName"}]""".formatted(vlad.userId()));
        assertThat(changesOf(away)).containsExactly("""
                DELETED [{"field":"mechanicId","before":"%s"},{"field":"fromDay","before":"2027-01-14"},\
                {"field":"toDay","before":"2027-01-15"}]""".formatted(vlad.userId()), """
                CREATED [{"field":"mechanicId","after":"%s"},{"field":"fromDay","after":"2027-01-14"},\
                {"field":"toDay","after":"2027-01-15"}]""".formatted(vlad.userId()));
    }

    /** She made one for a car that she has sold since, and Dan has the car now. */
    @Test
    void erasesWhatACustomerHadAndNothingOfOthers() {
        UUID hers = book(visit("2027-01-12", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();
        UUID withHerOtherCar = book(visit("2027-01-13", "10:00", "11:00", vlad, shops.addVehicle(owner, ana)))
                .expect(201)
                .id();
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        giveTo(dan, "TRANSFER");
        UUID his = book(visit("2027-01-14", "10:00", "11:00", vlad, car))
                .expect(201)
                .id();

        shops.eraseCustomer(owner, ana);

        assertThat(jdbc.sql("SELECT id FROM appointments WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(UUID.class)
                        .list())
                .containsExactly(his)
                .doesNotContain(hers, withHerOtherCar);
    }

    private Map<String, Object> visit(
            String day, String start, String end, Session mechanic, UUID vehicle, Object... more) {
        Map<String, Object> visit =
                new HashMap<>(Map.of("day", day, "startTime", start, "endTime", end, "status", "CONFIRMED"));
        visit.put("mechanicId", mechanic == null ? null : mechanic.userId());
        visit.put("vehicleId", vehicle);
        for (int i = 0; i < more.length; i += 2) {
            visit.put(more[i].toString(), more[i + 1]);
        }
        return visit;
    }

    private ApiResponse book(Map<String, Object> visit) {
        return api.post("/appointments").as(owner).json(visit).send();
    }

    private ApiResponse bookWithKey(String key, Map<String, Object> visit) {
        return api.post("/appointments")
                .as(owner)
                .header("Idempotency-Key", key)
                .json(visit)
                .send();
    }

    private ApiResponse change(UUID id, int version, Map<String, Object> visit) {
        return api.put("/appointments/" + id)
                .as(owner)
                .json(with(visit, "version", version))
                .send();
    }

    private ApiResponse addTimeOff(Session mechanic, String from, String to) {
        Map<String, Object> days = new HashMap<>(Map.of("fromDay", from, "toDay", to));
        days.put("mechanicId", mechanic == null ? null : mechanic.userId());
        return api.post("/time-off").as(owner).json(days).send();
    }

    private ApiResponse deactivate(Session colleague) {
        return api.put("/users/" + colleague.userId())
                .as(owner)
                .json(Map.of("fullName", "Vlad Câmpean", "role", "MECHANIC", "active", false, "version", 0))
                .send();
    }

    private void giveTo(UUID customer, String mode) {
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(customer, mode, 0))
                .send()
                .expect(200);
    }

    private JsonNode get(UUID id) {
        return api.get("/appointments/" + id).as(owner).send().expect(200).json();
    }

    private String customerOf(UUID id) {
        return get(id).get("customer").get("name").stringValue();
    }

    private JsonNode calendar(String from, String to) {
        return api.get("/appointments?from=" + from + "&to=" + to)
                .as(owner)
                .send()
                .expect(200)
                .json();
    }

    private List<UUID> shownIn(String query) {
        JsonNode shown = api.get("/appointments?" + query)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("appointments");
        return StreamSupport.stream(shown.spliterator(), false)
                .map(visit -> UUID.fromString(visit.get("id").stringValue()))
                .toList();
    }

    /** In UTC. */
    private String timesOf(UUID id) {
        return jdbc.sql("""
                        SELECT to_char(starts_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI') || ' to '
                               || to_char(ends_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI')
                          FROM appointments WHERE id = ?""").param(id).query(String.class).single();
    }

    /** All in February, with nobody who does them. */
    private void addMany(int howMany) {
        jdbc.sql("""
                        INSERT INTO appointments (id, shop_id, kind, status, vehicle_id, customer_id, starts_at, ends_at,
                                                  version, created_at, updated_at)
                        SELECT gen_random_uuid(), ?, 'VISIT', 'CONFIRMED', ?, ?, start, start + interval '1 hour', 0, now(), now()
                          FROM generate_series(1, ?) AS n
                               CROSS JOIN LATERAL (SELECT timestamptz '2027-02-01 08:00Z' + n * interval '30 minutes' AS start) AS t""").params(owner.shopId(), car, ana, howMany).update();
    }

    /** The fewest of some tries: a colleague may still be told of what was booked last, and that reads too. */
    private long statementsOf(String day, int appointments) {
        return LongStream.generate(() -> countStatementsOf(day, appointments))
                .limit(3)
                .min()
                .getAsLong();
    }

    private long countStatementsOf(String day, int appointments) {
        Statistics statistics = database.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            assertThat(calendar(day, day).get("appointments")).hasSize(appointments);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private List<String> changesOf(UUID subject) {
        JsonNode entries = api.get("/audit-log?subjectId=" + subject)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items");
        return StreamSupport.stream(entries.spliterator(), false)
                .map(entry -> entry.get("action").stringValue() + " " + entry.get("changes"))
                .toList();
    }
}
