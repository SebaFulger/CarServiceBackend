package com.carservice.appointment;

import static com.carservice.support.Bodies.closure;
import static com.carservice.support.Bodies.erasure;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.with;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Whatever else locks a mechanic, a vehicle or an appointment while somebody is booking, in both orders. A deadlock would be a
 * 500 for one of the two. Where the order of the locks makes a difference, the test says which row they meet at.
 */
@IntegrationTest
class CalendarOverlapIT {

    private static final String DAY = LocalDate.now().plusDays(30).toString();

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private RowQueue queue;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private Session vlad;
    private UUID ana;
    private UUID car;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        vlad = shops.addColleague(owner, "MECHANIC");
        ana = shops.addCustomer(owner, "Ana Pop");
        car = shops.addVehicle(owner, ana);
    }

    /** Both need the mechanic and the vehicle. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void startsAJobWhileItsVehicleIsBookedAgain(boolean jobFirst) {
        UUID visit = booked(vlad, car, "10:00");

        List<ApiResponse> answers =
                meet("users", vlad.userId(), jobFirst, () -> startJob(visit), () -> book(vlad, car, "10:30"));

        answers.getFirst().expect(201);
        answers.getLast().expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
        assertThat(statusOf(visit)).isEqualTo("IN_SHOP");
    }

    /** A job without an appointment locks its vehicle first, and needs the mechanic only to exist. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void savesAnyOtherJobWhileItsVehicleIsBooked(boolean jobFirst) {
        List<ApiResponse> answers = meet(
                "users",
                vlad.userId(),
                jobFirst,
                () -> api.post("/service-records")
                        .as(vlad)
                        .json(newWork(car, vlad.userId()))
                        .send(),
                () -> book(vlad, car, "10:00"));

        assertThat(answers).allSatisfy(answer -> answer.expect(201));
    }

    /** The one that is moved is given to somebody whom the job has not locked. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void startsAJobWhileItsAppointmentIsGivenToSomebodyElse(boolean jobFirst) {
        UUID visit = booked(vlad, car, "10:00");

        List<ApiResponse> answers =
                meet("users", vlad.userId(), jobFirst, () -> startJob(visit), () -> move(visit, owner, car, "10:00"));

        answers.getFirst().expect(201);
        assertThat(answers.getLast().status()).isIn(200, 409);
        assertThat(statusOf(visit)).isEqualTo("IN_SHOP");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void finishesAJobWhileItsAppointmentIsMoved(boolean jobFirst) {
        UUID visit = booked(vlad, car, "10:00");
        UUID job = startJob(visit).expect(201).id();

        List<ApiResponse> answers = meet(
                "appointments",
                visit,
                jobFirst,
                () -> api.put("/service-records/" + job)
                        .as(vlad)
                        .json(workChange(vlad.userId(), 0))
                        .send(),
                () -> api.put("/appointments/" + visit)
                        .as(owner)
                        .json(with(visit(vlad, car, "14:00"), "version", 1))
                        .send());

        answers.getFirst().expect(200);
        if (jobFirst) {
            answers.getLast().expectError(409, "STALE_VERSION");
        } else {
            answers.getLast().expect(200);
        }
        assertThat(statusOf(visit)).isEqualTo("DONE");
    }

    /** The appointment loses its job, which writes it again, and PostgreSQL then compares it with the new one. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deletesAJobWhileItsVehicleIsBookedAgain(boolean deletionFirst) {
        UUID visit = booked(vlad, car, "10:00");
        UUID job = startJob(visit).expect(201).id();

        List<ApiResponse> answers = meet(
                "users",
                vlad.userId(),
                deletionFirst,
                () -> api.delete("/service-records/" + job).as(owner).send(),
                () -> book(vlad, car, "10:30"));

        answers.getFirst().expect(204);
        answers.getLast().expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deletesAVehicleWhileItIsBooked(boolean deletionFirst) {
        booked(vlad, car, "10:00");

        List<ApiResponse> answers = meet(
                "users",
                vlad.userId(),
                deletionFirst,
                () -> api.delete("/vehicles/" + car).as(owner).send(),
                () -> book(vlad, car, "14:00"));

        answers.getFirst().expect(204);
        if (deletionFirst) {
            answers.getLast().expectError(404, "VEHICLE_NOT_FOUND");
        } else {
            answers.getLast().expect(201);
        }
        assertThat(count("appointments WHERE vehicle_id = ? AND deleted_at IS NULL", car))
                .isZero();
    }

    @ParameterizedTest
    @CsvSource({"CORRECTION, true", "CORRECTION, false", "TRANSFER, true", "TRANSFER, false"})
    void givesAVehicleToSomebodyElseWhileItIsBooked(String mode, boolean ownerFirst) {
        UUID visit = booked(vlad, car, "10:00");
        UUID dan = shops.addCustomer(owner, "Dan Rus");

        List<ApiResponse> answers = meet(
                "users",
                vlad.userId(),
                ownerFirst,
                () -> api.put("/vehicles/" + car + "/customer")
                        .as(owner)
                        .json(ownerChange(dan, mode, 0))
                        .send(),
                () -> book(vlad, car, "14:00"));

        answers.getFirst().expect(200);
        UUID booked = answers.getLast().expect(201).id();
        boolean corrected = mode.equals("CORRECTION");
        assertThat(customerOf(visit)).isEqualTo(corrected ? "Dan Rus" : "Ana Pop");
        assertThat(customerOf(booked)).isEqualTo(corrected || ownerFirst ? "Dan Rus" : "Ana Pop");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void removesAColleagueWhileTheyAreBooked(boolean removalFirst) {
        List<ApiResponse> answers = meet(
                "users",
                vlad.userId(),
                removalFirst,
                () -> api.delete("/users/" + vlad.userId()).as(owner).send(),
                () -> book(vlad, car, "10:00"));

        answers.getFirst().expect(204);
        if (removalFirst) {
            answers.getLast().expectError(404, "USER_NOT_FOUND");
        } else {
            answers.getLast().expect(201);
        }
        assertThat(count("appointments WHERE mechanic_id = ?", vlad.userId())).isZero();
    }

    /** An erasure locks the owner first, and here he is the mechanic too. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void erasesACustomerWhoseVehicleIsBookedForTheOwner(boolean erasureFirst) {
        booked(owner, car, "10:00");

        List<ApiResponse> answers =
                meet("users", owner.userId(), erasureFirst, () -> erase(owner), () -> book(owner, car, "14:00"));

        answers.getFirst().expect(204);
        if (erasureFirst) {
            answers.getLast().expectError(404, "VEHICLE_NOT_FOUND");
        } else {
            answers.getLast().expect(201);
        }
        assertThat(count("appointments WHERE shop_id = ?", owner.shopId())).isZero();
    }

    /**
     * The appointment is of somebody who has sold the car, so the vehicle does not make the two take turns. Moving it writes
     * a message that names them.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void erasesACustomerWhileTheirAppointmentForASoldCarIsMoved(boolean erasureFirst) {
        shops.tellCustomersAbout(owner, "APPOINTMENT");
        UUID visit = bookedByNobody("10:00");
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(shops.addCustomer(owner, "Dan Rus"), "TRANSFER", 0))
                .send()
                .expect(200);

        List<ApiResponse> answers = meet(
                "customers",
                ana,
                erasureFirst,
                () -> erase(owner),
                () -> api.put("/appointments/" + visit)
                        .as(owner)
                        .json(with(withoutMechanic("14:00"), "version", 0))
                        .send());

        answers.getFirst().expect(204);
        if (erasureFirst) {
            answers.getLast().expectError(404, "APPOINTMENT_NOT_FOUND");
        } else {
            answers.getLast().expect(200);
        }
        assertThat(count("appointments WHERE id = ?", visit)).isZero();
        assertThat(count("customer_messages WHERE shop_id = ? AND customer_id IS NOT NULL", owner.shopId()))
                .isZero();
    }

    /**
     * The job is on a car that they have sold, so the vehicle does not make the two take turns. The erasure stops at a link to
     * another car of theirs, after it has taken the appointment and before it lets go of the job.
     */
    @Test
    void finishesTheJobOfASoldCarWhileTheOneWhoBroughtItIsBeingErased() {
        UUID job = startJob(booked(vlad, car, "10:00")).expect(201).id();
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(shops.addCustomer(owner, "Dan Rus"), "TRANSFER", 0))
                .send()
                .expect(200);
        UUID other = shops.addVehicle(owner, ana);
        shops.share(owner, other);
        UUID link = jdbc.sql("SELECT id FROM share_links WHERE vehicle_id = ?")
                .param(other)
                .query(UUID.class)
                .single();

        List<ApiResponse> answers = queue.at(
                "share_links",
                link,
                List.of(
                        () -> erase(owner),
                        () -> api.put("/service-records/" + job)
                                .as(vlad)
                                .json(workChange(vlad.userId(), 0))
                                .send()));

        assertThat(answers).extracting(ApiResponse::status).containsExactly(204, 200);
    }

    /**
     * The hour is that of an appointment which is being erased. Its job goes first, which writes the appointment again, so the
     * other booking has to wait at the mechanic. It would be compared with half of an erasure otherwise.
     */
    @Test
    void booksTheHourOfACustomerWhoIsBeingErased() {
        startJob(booked(vlad, car, "10:00")).expect(201);
        UUID other = shops.addVehicle(owner);

        List<ApiResponse> answers =
                queue.at("vehicles", car, List.of(() -> erase(owner), () -> book(vlad, other, "10:30")));

        answers.getFirst().expect(204);
        answers.getLast().expect(201);
    }

    /** Both lock two mechanics. One of them is the owner who erases, and the last who came to the shop. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void erasesACustomerWhileAVehicleOfTheSameMechanicsIsDeleted(boolean erasureFirst) {
        Session boss = shops.addColleague(owner, "OWNER");
        booked(vlad, car, "10:00");
        UUID other = shops.addVehicle(owner);
        booked(vlad, other, "14:00");
        booked(boss, other, "14:00");

        List<ApiResponse> answers = meet(
                "users",
                boss.userId(),
                erasureFirst,
                () -> erase(boss),
                () -> api.delete("/vehicles/" + other).as(owner).send());

        assertThat(answers).allSatisfy(answer -> answer.expect(204));
        assertThat(count("appointments WHERE shop_id = ? AND deleted_at IS NULL", owner.shopId()))
                .isZero();
    }

    /** Whoever has asked before is served. Nobody can ask afterwards. */
    @ParameterizedTest
    @CsvSource({"shops, true", "shops, false", "users, true", "users, false"})
    void closesTheShopWhileItsOwnerIsBooked(String table, boolean closureFirst) {
        List<ApiResponse> answers = meet(
                table,
                table.equals("shops") ? owner.shopId() : owner.userId(),
                closureFirst,
                () -> api.post("/shop/closure")
                        .as(owner)
                        .json(closure(owner.password()))
                        .send(),
                () -> book(owner, car, "10:00"));

        answers.getFirst().expect(200);
        answers.getLast().expect(201);
        api.get("/shop").as(owner).send().expectError(401, "UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void givesADayOffWhileItIsBooked(boolean dayOffFirst) {
        List<ApiResponse> answers = meet(
                "users",
                vlad.userId(),
                dayOffFirst,
                () -> api.post("/time-off")
                        .as(owner)
                        .json(Map.of("mechanicId", vlad.userId(), "fromDay", DAY, "toDay", DAY))
                        .send(),
                () -> book(vlad, car, "10:00"));

        if (dayOffFirst) {
            answers.getFirst().expect(201);
            answers.getLast().expectError(409, "MECHANIC_BUSY", "startTime TAKEN");
        } else {
            answers.getFirst().expectError(409, "MECHANIC_BUSY", "fromDay TAKEN");
            answers.getLast().expect(201);
        }
    }

    /** Two people swap the hours of two mechanics. Each locks only the one who gets something. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void movesTwoAppointmentsPastEachOther(boolean first) {
        UUID his = booked(vlad, car, "10:00");
        UUID mine = booked(owner, shops.addVehicle(owner), "14:00");

        List<ApiResponse> answers = meet(
                "users",
                first ? vlad.userId() : owner.userId(),
                first,
                () -> move(his, owner, car, "10:00"),
                () -> move(mine, vlad, car, "14:00"));

        assertThat(answers).allSatisfy(answer -> answer.expect(200));
    }

    /** @return the answers in the order of the requests, whichever came first */
    private List<ApiResponse> meet(
            String table, UUID row, boolean oneFirst, Supplier<ApiResponse> one, Supplier<ApiResponse> other) {
        List<ApiResponse> answers = queue.at(table, row, oneFirst ? List.of(one, other) : List.of(other, one));
        return oneFirst ? answers : answers.reversed();
    }

    private static Map<String, Object> visit(Session mechanic, UUID vehicle, String start) {
        String end = start.substring(0, 2) + ":59";
        return new HashMap<>(Map.of(
                "day",
                DAY,
                "startTime",
                start,
                "endTime",
                end,
                "status",
                "CONFIRMED",
                "mechanicId",
                mechanic.userId(),
                "vehicleId",
                vehicle));
    }

    private ApiResponse book(Session mechanic, UUID vehicle, String start) {
        return api.post("/appointments")
                .as(owner)
                .json(visit(mechanic, vehicle, start))
                .send();
    }

    private UUID booked(Session mechanic, UUID vehicle, String start) {
        return book(mechanic, vehicle, start).expect(201).id();
    }

    private Map<String, Object> withoutMechanic(String start) {
        return with(visit(vlad, car, start), "mechanicId", null);
    }

    private UUID bookedByNobody(String start) {
        return api.post("/appointments")
                .as(owner)
                .json(withoutMechanic(start))
                .send()
                .expect(201)
                .id();
    }

    private ApiResponse move(UUID id, Session mechanic, UUID vehicle, String start) {
        return api.put("/appointments/" + id)
                .as(owner)
                .json(with(visit(mechanic, vehicle, start), "version", 0))
                .send();
    }

    private ApiResponse startJob(UUID visit) {
        Map<String, Object> work = with(newWork(car, vlad.userId()), "status", "IN_PROGRESS");
        return api.post("/service-records")
                .as(vlad)
                .json(with(work, "appointmentId", visit))
                .send();
    }

    private ApiResponse erase(Session by) {
        return api.post("/customers/" + ana + "/erasure")
                .as(by)
                .json(erasure(by.password()))
                .send();
    }

    private String statusOf(UUID visit) {
        return api.get("/appointments/" + visit)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("status")
                .stringValue();
    }

    private String customerOf(UUID visit) {
        return api.get("/appointments/" + visit)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("customer")
                .get("name")
                .stringValue();
    }

    private long count(String what, UUID id) {
        return jdbc.sql("SELECT count(*) FROM " + what)
                .param(id)
                .query(Long.class)
                .single();
    }
}
