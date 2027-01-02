package com.carservice.appointment;

import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.with;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** An appointment that becomes a job. No job is refused because of the calendar. It is Tuesday, 12 January 2027. */
@IntegrationTest
class AppointmentsOfJobsIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private ShopRows rows;

    private Session owner;
    private Session vlad;
    private UUID car;

    @BeforeEach
    void openAShopWithAMechanic() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.registerOwner();
        vlad = shops.addColleague(owner, "MECHANIC", "Vlad Câmpean");
        car = shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop"));
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** The job starts, and then it is finished. */
    @ParameterizedTest
    @CsvSource({
        "CONFIRMED, IN_SHOP",
        "IN_SHOP, IN_SHOP",
        "REQUESTED, REQUESTED",
        "CANCELLED, CANCELLED",
        "NO_SHOW, NO_SHOW",
        "DONE, DONE"
    })
    void followsItsJob(String before, String started) {
        UUID visit = book(before, car);

        UUID job = start(visit, car, "IN_PROGRESS").expect(201).id();

        assertThat(get(visit).get("status").stringValue()).isEqualTo(started);
        assertThat(get(visit).get("serviceRecordId").stringValue()).isEqualTo(job.toString());
        changeJob(job, 0, "DRAFT").expect(200);
        assertThat(get(visit).get("status").stringValue()).isEqualTo(started);

        changeJob(job, 1, "DONE").expect(200);
        assertThat(get(visit).get("status").stringValue()).isEqualTo("DONE");
    }

    /** Written down in the evening, or invoiced at once. */
    @ParameterizedTest
    @CsvSource({"DONE", "INVOICED"})
    void isDoneWithAJobThatIsDoneAlready(String status) {
        UUID visit = book("CONFIRMED", car);

        api.post("/service-records")
                .as(owner)
                .json(with(with(newWork(car, owner.userId()), "status", status), "appointmentId", visit))
                .send()
                .expect(201);

        assertThat(get(visit).get("status").stringValue()).isEqualTo("DONE");
    }

    /** Somebody corrects the appointment by hand, and then a word in the job. */
    @Test
    void isNotFinishedAgainByAnEditOfAFinishedJob() {
        UUID visit = book("CONFIRMED", car);
        UUID job = start(visit, car, "DONE").expect(201).id();
        changeVisit(visit, 1, with(visit("NO_SHOW", car), "notes", "Era alt client"))
                .expect(200);

        changeJob(job, 0, "DONE").expect(200);

        assertThat(get(visit).get("status").stringValue()).isEqualTo("NO_SHOW");
    }

    /** A colleague has cancelled it while the phone had no signal, and has booked somebody else. */
    @Test
    void doesNotRefuseTheJobOfAnAppointmentThatIsGone() {
        UUID visit = book("CONFIRMED", car);
        changeVisit(visit, 0, visit("CANCELLED", car)).expect(200);
        UUID other = book("CONFIRMED", shops.addVehicle(owner));

        start(visit, car, "IN_PROGRESS").expect(201);

        assertThat(get(visit).get("status").stringValue()).isEqualTo("CANCELLED");
        assertThat(get(other).get("status").stringValue()).isEqualTo("CONFIRMED");
    }

    @Test
    void takesTheVehicleOfTheJobWithItsCustomer() {
        UUID visit = bookStranger();

        UUID job = start(visit, car, "IN_PROGRESS").expect(201).id();

        JsonNode shown = get(visit);
        assertThat(shown.get("vehicle").get("id").stringValue()).isEqualTo(car.toString());
        assertThat(shown.get("customer").get("name").stringValue()).isEqualTo("Ana Pop");
        assertThat(shown.get("serviceRecordId").stringValue()).isEqualTo(job.toString());
        assertThat(shown.has("contactName") || shown.has("contactPhone")).isFalse();
    }

    /** Otherwise the shop could not tell him that his car is ready. */
    @Test
    void keepsTheNumberOfSomebodyWhoIsNoCustomerYet() {
        UUID visit = bookStranger();

        start(visit, shops.addVehicle(owner), "IN_PROGRESS").expect(201);

        assertThat(get(visit).get("contactName").stringValue()).isEqualTo("Ion Popescu");
        assertThat(get(visit).get("contactPhone").stringValue()).isEqualTo("0744 123 456");
    }

    /** It may have been written hours ago without a signal, and the form does not show the appointment. */
    @Test
    void isLeftOutOfAJobThatItIsNotFor() {
        Session stranger = shops.registerOwner();
        UUID ofAnotherVehicle = book("CONFIRMED", shops.addVehicle(owner));
        UUID ofAnotherShop = shops.addAppointment(stranger);
        String before = get(ofAnotherVehicle).toString();
        List<String> theirs = rows.of(stranger.shopId());

        for (UUID wrong : List.of(ofAnotherVehicle, ofAnotherShop, shops.addTimeOff(owner), UUID.randomUUID())) {
            List<String> logged = log();

            ApiResponse job = start(wrong, car, "IN_PROGRESS").expect(201);

            assertThat(job.text()).doesNotContain(wrong.toString());
            // Not even that there was one, or the log would tell an id of another shop from a made-up one.
            assertThat(log())
                    .filteredOn(entry -> !logged.contains(entry))
                    .singleElement()
                    .asString()
                    .contains(job.id().toString())
                    .doesNotContain(wrong.toString(), "appointment");
        }

        assertThat(get(ofAnotherVehicle)).hasToString(before);
        assertThat(rows.of(stranger.shopId())).isEqualTo(theirs);
    }

    @Test
    void forgetsAJobThatIsDeletedAndCanBecomeAnother() {
        UUID visit = book("CONFIRMED", car);
        UUID job = start(visit, car, "IN_PROGRESS").expect(201).id();

        api.delete("/service-records/" + job).as(owner).send().expect(204);

        assertThat(get(visit).has("serviceRecordId")).isFalse();
        assertThat(get(visit).get("status").stringValue()).isEqualTo("IN_SHOP");
        UUID next = start(visit, car, "DONE").expect(201).id();
        assertThat(get(visit).get("serviceRecordId").stringValue()).isEqualTo(next.toString());
    }

    /** It was the wrong car, so the job has nothing to do with it. */
    @Test
    void letsGoOfItsJobWithTheVehicle() {
        UUID visit = book("CONFIRMED", car);
        UUID job = start(visit, car, "IN_PROGRESS").expect(201).id();

        changeVisit(visit, 1, visit("CONFIRMED", shops.addVehicle(owner))).expect(200);
        changeJob(job, 0, "DONE").expect(200);

        assertThat(get(visit).has("serviceRecordId")).isFalse();
        assertThat(get(visit).get("status").stringValue()).isEqualTo("CONFIRMED");
    }

    private List<String> log() {
        return rows.of(owner.shopId()).stream()
                .filter(row -> row.startsWith("audit_log "))
                .toList();
    }

    private static Map<String, Object> visitAtTen(String status) {
        return new HashMap<>(Map.of("day", "2027-01-12", "startTime", "10:00", "endTime", "11:00", "status", status));
    }

    private Map<String, Object> visit(String status, UUID vehicle) {
        return with(with(visitAtTen(status), "vehicleId", vehicle), "mechanicId", vlad.userId());
    }

    private UUID book(String status, UUID vehicle) {
        return book(visit(status, vehicle));
    }

    private UUID bookStranger() {
        return book(with(with(visitAtTen("CONFIRMED"), "contactName", "Ion Popescu"), "contactPhone", "0744 123 456"));
    }

    private UUID book(Map<String, Object> visit) {
        return api.post("/appointments")
                .as(owner)
                .json(visit)
                .send()
                .expect(201)
                .id();
    }

    private ApiResponse changeVisit(UUID id, int version, Map<String, Object> visit) {
        return api.put("/appointments/" + id)
                .as(owner)
                .json(with(visit, "version", version))
                .send();
    }

    private ApiResponse start(UUID visit, UUID vehicle, String status) {
        return api.post("/service-records")
                .as(vlad)
                .json(with(with(newWork(vehicle, vlad.userId()), "status", status), "appointmentId", visit))
                .send();
    }

    private ApiResponse changeJob(UUID job, int version, String status) {
        return api.put("/service-records/" + job)
                .as(vlad)
                .json(with(workChange(vlad.userId(), version), "status", status))
                .send();
    }

    private JsonNode get(UUID id) {
        return api.get("/appointments/" + id).as(owner).send().expect(200).json();
    }
}
