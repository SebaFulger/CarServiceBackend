package com.carservice.push;

import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.newAppointment;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.settingsChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.appointment.WorkingDays;
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.message.DueVehicles;
import com.carservice.shop.ShopRepository;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.PushServer;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import com.carservice.tenancy.TenantScope;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** Who hears in the morning that there is something to do (ADR 0023). It is Tuesday, 12 January 2027, 08:00 in Bucharest. */
@IntegrationTest
class MorningIT {

    private static final Instant EIGHT = Instant.parse("2027-01-12T06:00:00Z");
    private static final String MORNING = "Vezi ce ai azi /today";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private PushServer server;

    @Autowired
    private MorningJob job;

    @Autowired
    private MorningNotices notices;

    @Autowired
    private WorkingDays workingDays;

    @Autowired
    private DueVehicles dueVehicles;

    @Autowired
    private PushDevices devices;

    @Autowired
    private OpenSessionRepository sessions;

    @Autowired
    private List<PushService> services;

    @Autowired
    private ShopRepository shopRows;

    @Autowired
    private RowQueue rowQueue;

    @Autowired
    private FeatureSwitches switches;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private Session ioana;
    private Phones phones;
    private String phoneOfOwner;
    private String phoneOfIoana;

    @BeforeEach
    void openAShopAtEight() {
        openAShopAt(EIGHT);
    }

    private void openAShopAt(Instant moment) {
        clock.moveTo(moment);
        owner = shops.registerOwner();
        ioana = shops.addColleague(owner, "MECHANIC", "Ioana Rusu");
        phones = new Phones(api, shops, server, owner);
        phoneOfOwner = phones.add(owner);
        phoneOfIoana = phones.add(ioana);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
        switches.change(Feature.PHONE_NOTIFICATIONS, true, "Gata", UUID.randomUUID());
    }

    /** The mechanic has it, the owner sees all of the shop, and the third has nothing. */
    @Test
    void tellsWhoeverHasAnAppointmentTodayOnce() {
        book("2027-01-12", "CONFIRMED", ioana);

        for (String time : List.of("06:00:00", "06:05:00", "06:30:00", "07:59:59")) {
            clock.moveTo(Instant.parse("2027-01-12T" + time + "Z"));
            tellEverybody();
        }

        assertThat(phones.saidOn(phoneOfIoana)).containsExactly(MORNING);
        assertThat(phones.saidOn(phoneOfOwner)).containsExactly(MORNING);
        assertThat(phones.saidToTheWitness()).isEmpty();

        clock.moveTo(Instant.parse("2027-01-13T06:00:00Z"));
        book("2027-01-13", "REQUESTED", ioana);
        tellEverybody();
        assertThat(phones.saidOn(phoneOfIoana)).filteredOn(MORNING::equals).hasSize(2);
    }

    /** All of it. It is kept for four hours, so that a phone that is switched on tomorrow does not show it. */
    @Test
    void saysNothingAboutTheDay() {
        book("2027-01-12", "CONFIRMED", ioana);

        tellEverybody();

        assertThat(server.messagesTo(phoneOfIoana))
                .singleElement()
                .satisfies(message ->
                        assertThat(message.json()).isEqualTo(new JsonMapper().readTree("""
                        {"message": {"token": "%s", "notification": {"title": "CarService", "body": "Vezi ce ai azi"},
                                     "data": {"path": "/today"},
                                     "android": {"priority": "HIGH", "ttl": "14400s"}}}""".formatted(phoneOfIoana))));
    }

    /** In Bucharest it is two hours later than in UTC in winter, and three in summer. */
    @ParameterizedTest
    @CsvSource({
        "2027-01-12T05:58:00Z, false",
        "2027-01-12T06:00:00Z, true",
        "2027-01-12T07:59:50Z, true",
        "2027-01-12T08:00:00Z, false",
        "2027-03-29T04:58:00Z, false",
        "2027-03-29T05:00:00Z, true",
        "2027-03-29T07:00:00Z, false"
    })
    void waitsForEightAndSendsNothingAfterTen(Instant moment, boolean told) {
        openAShopAt(moment);
        book(moment.toString().substring(0, 10), "CONFIRMED", ioana);

        tellEverybody();

        assertThat(phones.saidOn(phoneOfIoana)).filteredOn(MORNING::equals).hasSize(told ? 1 : 0);
        assertThat(movedOn(ioana)).isEqualTo(told);
    }

    /** At eight in Bucharest it is six in Lisbon. */
    @Test
    void goesByTheClockOfTheShop() {
        jdbc.sql("UPDATE shops SET time_zone = 'Europe/Lisbon' WHERE id = ?")
                .param(owner.shopId())
                .update();
        book("2027-01-12", "CONFIRMED", ioana);

        tellEverybody();
        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        tellEverybody();
        assertThat(phones.saidOn(phoneOfIoana)).containsExactly(MORNING);
    }

    @ParameterizedTest
    @CsvSource({
        "REQUESTED, true",
        "CONFIRMED, true",
        "IN_SHOP, true",
        "DONE, false",
        "CANCELLED, false",
        "NO_SHOW, false"
    })
    void countsOnlyAppointmentsThatAreStillToDo(String status, boolean told) {
        book("2027-01-12", status, ioana);

        tellEverybody();

        assertThat(phones.saidOn(phoneOfIoana)).hasSize(told ? 1 : 0);
        assertThat(phones.saidOn(phoneOfOwner)).hasSize(told ? 1 : 0);
    }

    /** Midnight in Bucharest is 22:00 UTC. */
    @Test
    void countsOnlyToday() {
        book("2027-01-13", "CONFIRMED", ioana);
        UUID yesterday = book("2027-01-12", "CONFIRMED", ioana);
        jdbc.sql("""
                        UPDATE appointments SET starts_at = '2027-01-11T21:00:00Z', ends_at = '2027-01-11T21:59:59Z'
                         WHERE id = ?""").param(yesterday).update();

        tellEverybody();

        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
        assertThat(phones.saidOn(phoneOfOwner)).isEmpty();
    }

    @Test
    void tellsOwnersOfAnAppointmentThatNobodyHasYet() {
        book("2027-01-12", "CONFIRMED", null);

        tellEverybody();

        assertThat(phones.saidOn(phoneOfOwner)).containsExactly(MORNING);
        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
    }

    /** Tuesday is a usual day, Sunday is not. */
    @ParameterizedTest
    @CsvSource({"2027-01-12, true", "2027-01-17, false"})
    void tellsOwnersOfVehiclesToCallOnlyWhileTheShopIsOpen(String day, boolean told) {
        clock.moveTo(Instant.parse(day + "T06:00:00Z"));
        addVehicleToCall();

        tellEverybody();

        assertThat(phones.saidOn(phoneOfOwner)).hasSize(told ? 1 : 0);
        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
    }

    @Test
    void goesByTheHoursThatTheOwnerHasSet() {
        addVehicleToCall();
        // Monday and Saturday
        api.put("/shop/settings").as(owner).json(settingsChange(-1)).send().expect(200);

        tellEverybody();
        assertThat(phones.saidOn(phoneOfOwner)).isEmpty();

        clock.moveTo(Instant.parse("2027-01-16T06:00:00Z"));
        tellEverybody();
        assertThat(phones.saidOn(phoneOfOwner)).containsExactly(MORNING);
    }

    @Test
    void doesNotAskAClosedShopToCallAnybody() {
        addVehicleToCall();
        addTimeOff(null);

        tellEverybody();

        assertThat(phones.saidOn(phoneOfOwner)).isEmpty();
    }

    @Test
    void leavesWhoeverIsAwayAlone() {
        book("2027-01-12", "REQUESTED", ioana);
        addTimeOff(ioana);
        addTimeOff(owner);

        tellEverybody();

        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
        assertThat(phones.saidOn(phoneOfOwner)).isEmpty();
    }

    @Test
    void neverTellsReadOnlyOrFormerColleagues() {
        Session reader = shops.addColleague(owner, "READ_ONLY");
        String phoneOfReader = phones.add(reader);
        book("2027-01-12", "CONFIRMED", ioana);
        api.put("/users/" + ioana.userId())
                .as(owner)
                .json(with(colleagueChange(0), "active", false))
                .send()
                .expect(200);

        tellEverybody();

        assertThat(phones.saidOn(phoneOfReader)).isEmpty();
        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
        assertThat(movedOn(reader)).isFalse();
        assertThat(movedOn(ioana)).isFalse();
    }

    @Test
    void tellsNobodyInAnotherShop() {
        Session stranger = shops.registerOwner();
        Phones theirs = new Phones(api, shops, server, stranger);
        String phoneOfStranger = theirs.add(stranger);
        book("2027-01-12", "CONFIRMED", ioana);
        addVehicleToCall();

        tellEverybody();
        theirs.waitForAll(stranger);

        assertThat(theirs.saidOn(phoneOfStranger)).isEmpty();
        assertThat(theirs.saidToTheWitness()).isEmpty();
        assertThat(movedOn(stranger)).isTrue();
    }

    @Test
    void sendsNothingForASuspendedShop() {
        book("2027-01-12", "CONFIRMED", ioana);
        jdbc.sql("UPDATE shops SET status = 'SUSPENDED' WHERE id = ?")
                .param(owner.shopId())
                .update();

        job.tellEverybody();

        jdbc.sql("UPDATE shops SET status = 'ACTIVE' WHERE id = ?")
                .param(owner.shopId())
                .update();
        phones.waitForAll(owner);
        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
        assertThat(movedOn(ioana)).isFalse();
    }

    /** What is booked for them at 08:20 brings the other sentence, and not both. */
    @Test
    void doesNotComeBackForWhatIsBookedLater() {
        tellEverybody();
        clock.moveTo(Instant.parse("2027-01-12T06:20:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        UUID visit = bookAs(owner, "2027-01-12", "CONFIRMED", ioana);

        tellEverybody();

        assertThat(phones.saidOn(phoneOfIoana)).containsExactly("Ai o programare nouă /appointments/" + visit);
    }

    /** Both have found somebody who waits, and only the one that changes the row may send. */
    @Test
    void movesAColleagueOnForOneOfTwoAtOnce() {
        LocalDate today = LocalDate.of(2027, 1, 12);
        var moved = new AtomicInteger();
        Supplier<ApiResponse> instance = () -> {
            moved.addAndGet(TenantScope.inShop(owner.shopId(), () -> notices.moveOn(ioana.userId(), today)));
            return null;
        };

        rowQueue.at("users", ioana.userId(), List.of(instance, instance));

        assertThat(moved).hasValue(1);
        assertThat(jdbc.sql("SELECT version FROM users WHERE id = ?")
                        .param(ioana.userId())
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void tellsEachColleagueOnceWithTwoInstances() {
        book("2027-01-12", "CONFIRMED", ioana);
        Notifier other = new Notifier(devices, sessions, shopRows, switches, services, clock);
        var second = new MorningJob(notices, workingDays, dueVehicles, other, shopRows, clock);
        try {
            for (int i = 0; i < 3; i++) {
                job.tellEverybody();
                second.tellEverybody();
            }
            phones.waitForAll(owner);
        } finally {
            other.stop();
        }

        assertThat(phones.saidOn(phoneOfIoana)).containsExactly(MORNING);
        assertThat(phones.saidOn(phoneOfOwner)).containsExactly(MORNING);
    }

    /** One that stopped after moving the row, before it could send. The next one starts at 08:10. */
    @Test
    void doesNotSendAgainAfterARestart() {
        book("2027-01-12", "CONFIRMED", ioana);
        jdbc.sql("UPDATE users SET morning_notice_on = '2027-01-12' WHERE id = ?")
                .param(ioana.userId())
                .update();
        clock.moveTo(Instant.parse("2027-01-12T06:10:00Z"));
        Notifier afterwards = new Notifier(devices, sessions, shopRows, switches, services, clock);
        try {
            new MorningJob(notices, workingDays, dueVehicles, afterwards, shopRows, clock).tellEverybody();
            phones.waitForAll(owner);
        } finally {
            afterwards.stop();
        }

        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
    }

    /** Somebody has switched it off at eight, and on again at ten. Then it is no morning any more. */
    @Test
    void tellsNobodyWhileItIsSwitchedOffNorAfterwards() {
        book("2027-01-12", "CONFIRMED", ioana);
        switches.change(Feature.PHONE_NOTIFICATIONS, false, "Trimite prea mult", UUID.randomUUID());
        job.tellEverybody();
        // Before the clock moves on, because what runs in another thread asks for the time again.
        await().during(Duration.ofMillis(500)).until(() -> !movedOn(ioana));

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        switches.change(Feature.PHONE_NOTIFICATIONS, true, "S-a reparat", UUID.randomUUID());
        tellEverybody();

        assertThat(phones.saidOn(phoneOfIoana)).isEmpty();
        assertThat(phones.saidOn(phoneOfOwner)).isEmpty();
        assertThat(movedOn(ioana)).isFalse();
    }

    @Test
    void movesNobodyOnWithoutAKeyForAnyPlatform() {
        Notifier off = new Notifier(devices, sessions, shopRows, switches, List.of(), clock);

        new MorningJob(notices, workingDays, dueVehicles, off, shopRows, clock).tellEverybody();

        assertThat(movedOn(ioana)).isFalse();
    }

    /** An owner has the colleague open, and saves after eight. */
    @Test
    void disturbsNobodyWhoIsEditingAColleague() {
        tellEverybody();
        assertThat(movedOn(ioana)).isTrue();

        api.put("/users/" + ioana.userId())
                .as(owner)
                .json(colleagueChange(0))
                .send()
                .expect(200);

        assertThat(movedOn(ioana)).isTrue();
    }

    private void tellEverybody() {
        job.tellEverybody();
        owner = shops.signIn(owner.email(), owner.password());
        phones.waitForAll(owner);
    }

    private boolean movedOn(Session colleague) {
        return jdbc.sql("SELECT morning_notice_on IS NOT NULL FROM users WHERE id = ?")
                .param(colleague.userId())
                .query(Boolean.class)
                .single();
    }

    /** By the colleague, who then hears nothing of it, or by the owner for nobody. */
    private UUID book(String day, String status, Session mechanic) {
        Session caller = mechanic == null ? owner : mechanic;
        return bookAs(shops.signIn(caller.email(), caller.password()), day, status, mechanic);
    }

    private UUID bookAs(Session caller, String day, String status, Session mechanic) {
        Map<String, Object> body = new HashMap<>(newAppointment());
        body.putAll(Map.of("day", day, "status", status));
        body.put("mechanicId", mechanic == null ? null : mechanic.userId());
        return api.post("/appointments")
                .as(caller)
                .json(body)
                .send()
                .expect(201)
                .id();
    }

    /** Its road tax runs out on 25 January, and its customer has a phone. */
    private void addVehicleToCall() {
        owner = shops.signIn(owner.email(), owner.password());
        api.post("/vehicles")
                .as(owner)
                .json(with(
                        with(newVehicle(), "customerId", shops.addCustomer(owner, "Dan Rus")),
                        "roadTaxExpiresOn",
                        "2027-01-25"))
                .send()
                .expect(201);
    }

    /** @param colleague null for the whole shop. Yesterday, today and tomorrow */
    private void addTimeOff(Session colleague) {
        Map<String, Object> body = new HashMap<>(Map.of("fromDay", "2027-01-11", "toDay", "2027-01-13"));
        body.put("mechanicId", colleague == null ? null : colleague.userId());
        api.post("/time-off").as(owner).json(body).send().expect(201);
    }
}
