package com.carservice.push;

import static com.carservice.support.Bodies.newAppointment;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.PushServer;
import com.carservice.support.Session;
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
import tools.jackson.databind.json.JsonMapper;

/** Who hears that an appointment was made, changed or cancelled (ADR 0023). It is Tuesday, 12 January 2027, 12:00. */
@IntegrationTest
class AppointmentNewsIT {

    private static final String NEW = "Ai o programare nouă /appointments/";
    private static final String CHANGED = "O programare s-a schimbat /appointments/";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private PushServer server;

    @Autowired
    private FeatureSwitches switches;

    @Autowired
    private TestClock clock;

    private Session owner;
    private Session ioana;
    private Session vlad;
    private Phones phones;
    private String phoneOfOwner;
    private String phoneOfIoana;
    private String phoneOfVlad;
    private UUID car;

    @BeforeEach
    void openAShop() {
        clock.moveTo(Instant.parse("2027-01-12T10:00:00Z"));
        owner = shops.registerOwner();
        ioana = shops.addColleague(owner, "MECHANIC", "Ioana Rusu");
        vlad = shops.addColleague(owner, "MECHANIC", "Vlad Pop");
        phones = new Phones(api, shops, server, owner);
        phoneOfOwner = phones.add(owner);
        phoneOfIoana = phones.add(ioana);
        phoneOfVlad = phones.add(vlad);
        car = shops.addVehicle(owner);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
        switches.change(Feature.PHONE_NOTIFICATIONS, true, "Gata", UUID.randomUUID());
    }

    @Test
    void tellsTheMechanicOfAnAppointmentThatSomebodyElseHasMade() {
        UUID visit = book(owner, Map.of());

        phones.waitForAll(owner);

        assertThat(phones.saidOn(phoneOfIoana)).containsExactly(NEW + visit);
        assertThat(phones.saidOn(phoneOfOwner)).isEmpty();
        assertThat(phones.saidOn(phoneOfVlad)).isEmpty();
    }

    /** What happened while it was off is in the app, and nothing is made up for. */
    @Test
    void tellsNobodyWhileItIsSwitchedOff() {
        switches.change(Feature.PHONE_NOTIFICATIONS, false, "Trimite prea mult", UUID.randomUUID());
        book(owner, Map.of());

        switches.change(Feature.PHONE_NOTIFICATIONS, true, "S-a reparat", UUID.randomUUID());
        UUID later = book(owner, Map.of("day", "2027-01-20"));
        phones.waitForAll(owner);

        assertThat(phones.saidOn(phoneOfIoana)).containsExactly(NEW + later);
    }

    /** The whole message. A name, a plate or a time in it could be read by whoever stands at the workbench. */
    @Test
    void saysNothingAboutTheAppointment() {
        UUID visit = book(owner, Map.of());
        phones.waitForAll(owner);

        assertThat(server.messagesTo(phoneOfIoana))
                .singleElement()
                .satisfies(message -> assertThat(message.json())
                        .isEqualTo(new JsonMapper().readTree("""
                        {"message": {"token": "%s", "notification": {"title": "CarService", "body": "Ai o programare nouă"},
                                     "data": {"path": "/appointments/%s"},
                                     "android": {"priority": "HIGH", "ttl": "86400s"}}}""".formatted(phoneOfIoana, visit))));
    }

    /** An appointment of Ioana's, and what somebody else makes of it. */
    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            value = {
                "day, 2027-01-20, changed, -",
                "startTime, 09:30, changed, -",
                "endTime, 11:30, changed, -",
                "vehicleId, another car, changed, -",
                "status, CANCELLED, changed, -",
                "mechanicId, Vlad, changed, new",
                "mechanicId, nobody, changed, -",
                "status, REQUESTED, -, -",
                "status, IN_SHOP, -, -",
                "status, DONE, -, -",
                "status, NO_SHOW, -, -",
                "notes, Altceva, -, -"
            })
    void tellsWhoeverIsConcerned(String field, String value, String ioanaHears, String vladHears) {
        UUID visit = book(ioana, Map.of());

        change(owner, visit, Map.of(field, valueOf(value)), 0);
        phones.waitForAll(owner);

        assertThat(phones.saidOn(phoneOfIoana))
                .isEqualTo("changed".equals(ioanaHears) ? List.of(CHANGED + visit) : List.of());
        assertThat(phones.saidOn(phoneOfVlad)).isEqualTo("new".equals(vladHears) ? List.of(NEW + visit) : List.of());
        assertThat(phones.saidOn(phoneOfOwner)).isEmpty();
    }

    @Test
    void tellsNobodyWhatTheyHaveDoneThemselves() {
        UUID visit = book(ioana, Map.of());
        change(ioana, visit, Map.of("day", "2027-01-20"), 0);
        // She gives it away, and only he has not known.
        change(ioana, visit, Map.of("day", "2027-01-20", "mechanicId", vlad.userId()), 1);
        // He takes the next one of hers.
        UUID other = book(ioana, Map.of("startTime", "14:00", "endTime", "15:00"));
        change(vlad, other, Map.of("startTime", "14:00", "endTime", "15:00", "mechanicId", vlad.userId()), 0);

        phones.waitForAll(owner);

        assertThat(phones.saidOn(phoneOfVlad)).containsExactly(NEW + visit);
        assertThat(phones.saidOn(phoneOfIoana)).containsExactly(CHANGED + other);
    }

    @Test
    void takesACancelledOneThatIsBackForNew() {
        UUID visit = book(ioana, Map.of("status", "CANCELLED"));
        change(owner, visit, Map.of("status", "CANCELLED", "day", "2027-01-20"), 0);
        phones.waitForAll(owner);
        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();

        change(owner, visit, Map.of("status", "CONFIRMED", "day", "2027-01-20"), 1);
        phones.waitForAll(owner);

        assertThat(phones.saidOn(phoneOfIoana)).containsExactly(NEW + visit);
    }

    /** From 10:00 to 11:00, and it is noon. */
    @Test
    void saysNothingOfWhatIsOver() {
        UUID visit = book(owner, Map.of("day", "2027-01-12"));
        change(owner, visit, Map.of("day", "2027-01-12", "startTime", "09:00"), 0);
        change(owner, visit, Map.of("day", "2027-01-12", "startTime", "09:00", "status", "CANCELLED"), 1);
        UUID now = book(owner, Map.of("day", "2027-01-12", "startTime", "11:00", "endTime", "12:30"));

        phones.waitForAll(owner);

        assertThat(phones.saidOn(phoneOfIoana)).containsExactly(NEW + now);
    }

    @Test
    void saysNothingWhenAJobBeginsOrEnds() {
        UUID visit = book(ioana, Map.of("day", "2027-01-12", "startTime", "11:00", "endTime", "14:00"));
        UUID work = api.post("/service-records")
                .as(owner)
                .json(with(
                        with(with(newWork(car, vlad.userId()), "status", "IN_PROGRESS"), "appointmentId", visit),
                        "serviceDate",
                        "2027-01-12"))
                .send()
                .expect(201)
                .id();
        api.delete("/service-records/" + work).as(owner).send().expect(204);

        phones.waitForAll(owner);

        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
    }

    @Test
    void saysItOnceForOneSaveAndNotForOneThatWasRefused() {
        Map<String, Object> body = appointment(Map.of());
        String key = UUID.randomUUID().toString();
        for (int i = 0; i < 3; i++) {
            api.post("/appointments")
                    .as(owner)
                    .header("Idempotency-Key", key)
                    .json(body)
                    .send()
                    .expect(201);
        }
        api.post("/appointments").as(owner).json(body).send().expectError(409, "MECHANIC_BUSY", "startTime TAKEN");

        phones.waitForAll(owner);

        assertThat(phones.saidOn(phoneOfIoana)).hasSize(1);
    }

    private Object valueOf(String name) {
        return switch (name) {
            case "Vlad" -> vlad.userId();
            case "nobody" -> new Object[0];
            case "another car" -> shops.addVehicle(owner);
            default -> name;
        };
    }

    /** Of Ioana's, on 19 January from 10:00 to 11:00. */
    private Map<String, Object> appointment(Map<String, Object> change) {
        Map<String, Object> body = new HashMap<>(newAppointment());
        body.putAll(Map.of("day", "2027-01-19", "status", "CONFIRMED", "vehicleId", car, "mechanicId", ioana.userId()));
        change.forEach((field, value) -> body.put(field, value instanceof Object[] ? null : value));
        return body;
    }

    private UUID book(Session caller, Map<String, Object> change) {
        return api.post("/appointments")
                .as(caller)
                .json(appointment(change))
                .send()
                .expect(201)
                .id();
    }

    private void change(Session caller, UUID visit, Map<String, Object> change, int version) {
        api.put("/appointments/" + visit)
                .as(caller)
                .json(with(appointment(change), "version", version))
                .send()
                .expect(200);
    }
}
