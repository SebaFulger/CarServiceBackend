package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer.Mail;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** What customers hear about their appointments (ADR 0023). It is Tuesday, 12 January 2027, 12:00 in Bucharest. */
@IntegrationTest
class AppointmentMessageIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private MessageJob job;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private String email;
    private UUID ana;
    private UUID car;

    @BeforeEach
    void openAShopThatTellsItsCustomers() {
        clock.moveTo(Instant.parse("2027-01-12T10:00:00Z"));
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "APPOINTMENT");
        email = Bodies.newEmail();
        ana = shops.addCustomerWithEmail(owner, email);
        car = addCar("CJ 12 STF", ana);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void confirmsFiveMinutesLater() {
        book("2027-01-19", "10:00", "CONFIRMED");

        clock.moveTo(Instant.parse("2027-01-12T10:04:00Z"));
        messenger.send();
        assertThat(mailbox.unopened(email)).isEmpty();

        clock.moveTo(Instant.parse("2027-01-12T10:06:00Z"));
        messenger.send();
        assertThat(subjects()).containsExactly("Te așteptăm marți 19.01.2027 la 10:00 cu CJ12STF.");
    }

    @Test
    void saysOnceWhereAnAppointmentWasMovedToThreeTimesInFourMinutes() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        assertThat(subjects()).hasSize(1);

        for (String time : List.of("11:00", "12:00", "14:30")) {
            clock.advance(Duration.ofMinutes(1));
            move(visit, "2027-01-20", time, "CONFIRMED");
        }
        send(Duration.ofMinutes(10));

        assertThat(subjects()).containsExactly("Programarea pentru CJ12STF s-a mutat pe miercuri 20.01.2027 la 14:30.");
        send(Duration.ofHours(1));
        assertThat(subjects()).isEmpty();
    }

    @Test
    void confirmsOnceTheLastTimeOfOneThatWasMovedBeforeItWasAnnounced() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        for (String time : List.of("11:00", "12:00", "14:30")) {
            clock.advance(Duration.ofMinutes(1));
            move(visit, "2027-01-20", time, "CONFIRMED");
        }
        send(Duration.ofMinutes(10));

        assertThat(subjects()).containsExactly("Te așteptăm miercuri 20.01.2027 la 14:30 cu CJ12STF.");
    }

    @Test
    void saysNothingOfOneThatWasCancelledBeforeTheCustomerHeardOfIt() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        clock.advance(Duration.ofMinutes(2));
        move(visit, "2027-01-19", "10:00", "CANCELLED");
        send(Duration.ofMinutes(10));

        assertThat(subjects()).isEmpty();
        assertThat(log()).containsExactly("APPOINTMENT SKIPPED CHANGED");
    }

    /** With the time that they count on, and not the one it was moved to a moment before. */
    @Test
    void cancelsTheTimeThatTheCustomerKnows() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);

        move(visit, "2027-01-20", "11:00", "CONFIRMED");
        move(visit, "2027-01-20", "11:00", "CANCELLED");
        send(Duration.ofMinutes(6));
        assertThat(subjects()).containsExactly("Programarea din 19.01.2027, ora 10:00, pentru CJ12STF este anulată.");

        // Another change of what is cancelled is no news, and a new promise is one.
        change(visit, with(visit("2027-01-20", "11:00", "CANCELLED"), "notes", "Nu mai vine"));
        send(Duration.ofMinutes(6));
        assertThat(subjects()).isEmpty();
        move(visit, "2027-01-20", "11:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        assertThat(subjects()).containsExactly("Te așteptăm miercuri 20.01.2027 la 11:00 cu CJ12STF.");
    }

    @Test
    void saysNothingOfWhatWasOnlyAskedForOrOnlyHasAnotherNote() {
        UUID visit = book("2027-01-19", "10:00", "REQUESTED");
        send(Duration.ofMinutes(6));
        assertThat(log()).isEmpty();

        move(visit, "2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        assertThat(subjects()).hasSize(1);

        change(visit, with(visit("2027-01-19", "10:00", "CONFIRMED"), "notes", "Aduce piesele"));
        send(Duration.ofMinutes(6));
        assertThat(subjects()).isEmpty();
        assertThat(log()).containsExactly("APPOINTMENT SENT");
    }

    @Test
    void doesNotRemindOfWhatWasOnlyAskedFor() {
        book("2027-01-20", "15:00", "REQUESTED");

        clock.moveTo(Instant.parse("2027-01-19T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(log()).isEmpty();
    }

    /** It begins at 12:30, and somebody corrects it at 13:00. */
    @Test
    void saysNothingAboutATimeThatHasPassed() {
        UUID known = book("2027-01-12", "12:30", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);
        shops.tellCustomersAbout(owner);
        UUID unknown = book("2027-01-12", "12:30", "CONFIRMED");
        shops.tellCustomersAbout(owner, "APPOINTMENT");

        clock.moveTo(Instant.parse("2027-01-12T11:00:00Z"));
        change(unknown, with(visit("2027-01-12", "12:30", "CONFIRMED"), "notes", "Aduce piesele"));
        move(known, "2027-01-12", "12:30", "CANCELLED");
        send(Duration.ofMinutes(6));

        assertThat(log()).containsExactly("APPOINTMENT SENT");
    }

    /** Nobody has announced it before, and a change on the morning of the reminder makes up for that. */
    @Test
    void doesNotRemindRightAfterItHasAnnounced() {
        shops.tellCustomersAbout(owner);
        UUID visit = book("2027-01-20", "15:00", "CONFIRMED");
        shops.tellCustomersAbout(owner, "APPOINTMENT");
        clock.moveTo(Instant.parse("2027-01-19T07:00:00Z"));
        messenger.planFor(owner.shopId());
        change(visit, with(visit("2027-01-20", "15:00", "CONFIRMED"), "notes", "Aduce piesele"));
        send(Duration.ofMinutes(6));
        assertThat(subjects()).containsExactly("Te așteptăm miercuri 20.01.2027 la 15:00 cu CJ12STF.");

        clock.moveTo(Instant.parse("2027-01-19T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(subjects()).isEmpty();
        assertThat(log()).containsExactlyInAnyOrder("APPOINTMENT SENT", "APPOINTMENT_REMINDER SKIPPED CHANGED");
    }

    /** The notice waited when the backup was made, so it may have left after that. */
    @Test
    void doesNotAnnounceAgainWhatMayHaveBeenAnnouncedBeforeARestore() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        jdbc.sql("UPDATE customer_messages SET status = 'SKIPPED', reason = 'RESTORED' WHERE shop_id = ?")
                .param(owner.shopId())
                .update();
        jdbc.sql("UPDATE shop_settings SET messages_held = true WHERE shop_id = ?")
                .param(owner.shopId())
                .update();
        messenger.planFor(owner.shopId());

        change(visit, with(visit("2027-01-19", "10:00", "CONFIRMED"), "notes", "Aduce piesele"));
        send(Duration.ofMinutes(6));
        assertThat(subjects()).isEmpty();

        move(visit, "2027-01-19", "11:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        assertThat(subjects()).containsExactly("Programarea pentru CJ12STF s-a mutat pe marți 19.01.2027 la 11:00.");
    }

    /** Also about an appointment that stays in the calendar. */
    @Test
    void saysNothingToWhoeverWasArchivedOrHasSaidNoMeanwhile() {
        UUID dan = shops.addCustomerWithEmail(owner, Bodies.newEmail());
        book("2027-01-19", "10:00", "CONFIRMED");
        car = addCar("CJ 13 STF", dan);
        book("2027-01-19", "12:00", "CONFIRMED");
        api.post("/customers/" + ana + "/archive").as(owner).send().expect(200);
        api.put("/customers/" + dan)
                .as(owner)
                .json(with(with(Bodies.customerChange(0), "emailConsent", false), "smsConsent", false))
                .send()
                .expect(200);
        send(Duration.ofMinutes(6));

        assertThat(log()).containsExactlyInAnyOrder("APPOINTMENT SKIPPED CHANGED", "APPOINTMENT SKIPPED STOPPED");
    }

    /** Between the start of the API and its first planning. Only that knows what may have been sent after the backup. */
    @Test
    void leavesAShopAloneThatIsHeldAfterARestore() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        jdbc.sql("UPDATE customer_messages SET status = 'SKIPPED', reason = 'RESTORED' WHERE shop_id = ?")
                .param(owner.shopId())
                .update();
        jdbc.sql("UPDATE shop_settings SET messages_held = true WHERE shop_id = ?")
                .param(owner.shopId())
                .update();
        change(visit, with(visit("2027-01-19", "10:00", "CONFIRMED"), "notes", "Aduce piesele"));
        clock.advance(Duration.ofMinutes(6));
        job.sendDue();
        assertThat(subjects()).isEmpty();
        assertThat(log()).contains("APPOINTMENT WAITING");

        messenger.planAndSend(owner.shopId());
        assertThat(subjects()).isEmpty();
        assertThat(log()).contains("APPOINTMENT SKIPPED CHANGED");
    }

    /** At 21:00. The next morning at 9:00 is allowed for what a colleague has just done, reminders wait until 10:00. */
    @Test
    void announcesInTheMorningWhatWasConfirmedAtNight() {
        clock.moveTo(Instant.parse("2027-01-12T19:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        book("2027-01-19", "10:00", "CONFIRMED");

        clock.moveTo(Instant.parse("2027-01-13T06:59:00Z"));
        messenger.send();
        assertThat(mailbox.unopened(email)).isEmpty();
        clock.moveTo(Instant.parse("2027-01-13T07:00:00Z"));
        messenger.send();
        assertThat(subjects()).hasSize(1);
    }

    /** The clocks change on the first two days before, both Sundays. */
    @ParameterizedTest
    @CsvSource({
        "2027-03-29, 2027-03-28T06:59:00Z, 2027-03-28T07:00:00Z, luni",
        "2027-11-01, 2027-10-31T07:59:00Z, 2027-10-31T08:00:00Z, luni",
        "2027-01-20, 2027-01-19T07:59:00Z, 2027-01-19T08:00:00Z, miercuri"
    })
    void remindsTheDayBeforeAtTenAlsoOnASunday(String day, Instant tooEarly, Instant atTen, String weekday) {
        book(day, "15:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        String written = day.substring(8) + "." + day.substring(5, 7) + ".2027";
        assertThat(subjects()).containsExactly("Te așteptăm " + weekday + " " + written + " la 15:00 cu CJ12STF.");

        clock.moveTo(tooEarly);
        messenger.planAndSend(owner.shopId());
        assertThat(subjects()).isEmpty();
        clock.moveTo(atTen);
        messenger.planAndSend(owner.shopId());
        assertThat(subjects()).containsExactly("Te așteptăm mâine, " + written + ", la 15:00 cu CJ12STF.");

        for (int hours = 1; hours < 48; hours += 3) {
            clock.moveTo(atTen.plus(Duration.ofHours(hours)));
            messenger.planAndSend(owner.shopId());
        }
        assertThat(subjects()).isEmpty();
    }

    /** They have just heard of it. */
    @ParameterizedTest
    @ValueSource(strings = {"2027-01-13", "2027-01-12"})
    void doesNotRemindOfWhatWasAnnouncedOnTheDayBeforeOrOnTheDay(String day) {
        book(day, "18:00", "CONFIRMED");
        messenger.planFor(owner.shopId());
        send(Duration.ofMinutes(6));
        assertThat(subjects()).hasSize(1);

        for (String time : List.of("2027-01-12T15:00:00Z", "2027-01-13T08:00:00Z", "2027-01-13T12:00:00Z")) {
            clock.moveTo(Instant.parse(time));
            messenger.planAndSend(owner.shopId());
        }
        assertThat(subjects()).isEmpty();
        assertThat(log()).containsExactly("APPOINTMENT SENT");
    }

    /** The server was down on the day before, so "tomorrow" would be wrong. */
    @Test
    void remindsOnTheDayItselfIfItCouldNotBefore() {
        book("2027-01-19", "15:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);

        clock.moveTo(Instant.parse("2027-01-19T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(subjects()).containsExactly("Te așteptăm marți 19.01.2027 la 15:00 cu CJ12STF.");
    }

    @ParameterizedTest
    @CsvSource({
        "CANCELLED, 2027-01-20, 15:00",
        "NO_SHOW, 2027-01-20, 15:00",
        "CONFIRMED, 2027-01-21, 15:00",
        "CONFIRMED, 2027-01-20, 16:00"
    })
    void dropsAReminderOfWhatIsNoLongerTrue(String status, String day, String time) {
        UUID visit = book("2027-01-20", "15:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);
        clock.moveTo(Instant.parse("2027-01-19T07:00:00Z"));
        messenger.planFor(owner.shopId());
        assertThat(log()).containsExactly("APPOINTMENT_REMINDER WAITING", "APPOINTMENT SENT");

        clock.moveTo(Instant.parse("2027-01-19T07:58:00Z"));
        move(visit, day, time, status);
        clock.moveTo(Instant.parse("2027-01-19T08:00:00Z"));
        messenger.send();

        assertThat(subjects()).isEmpty();
        assertThat(log()).contains("APPOINTMENT_REMINDER SKIPPED CHANGED");
    }

    /** Nobody announced it, because the setting was off then. */
    @Test
    void cancelsWhatTheCustomerKnowsFromTheReminder() {
        shops.tellCustomersAbout(owner);
        UUID visit = book("2027-01-20", "15:00", "CONFIRMED");
        shops.tellCustomersAbout(owner, "APPOINTMENT");
        clock.moveTo(Instant.parse("2027-01-19T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(subjects()).containsExactly("Te așteptăm mâine, 20.01.2027, la 15:00 cu CJ12STF.");

        move(visit, "2027-01-20", "15:00", "CANCELLED");
        send(Duration.ofMinutes(6));

        assertThat(subjects()).containsExactly("Programarea din 20.01.2027, ora 15:00, pentru CJ12STF este anulată.");
    }

    @Test
    void tellsAnotherCustomerFromTheBeginning() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);
        String other = Bodies.newEmail();
        UUID theirs = addCar("CJ 13 STF", shops.addCustomerWithEmail(owner, other));

        change(visit, with(visit("2027-01-19", "10:00", "CONFIRMED"), "vehicleId", theirs));
        send(Duration.ofMinutes(6));

        assertThat(mailbox.next(other).subject()).isEqualTo("Te așteptăm marți 19.01.2027 la 10:00 cu CJ13STF.");
        assertThat(subjects()).isEmpty();
    }

    @Test
    void writesToNobodyWithoutACarOrConsentOrIfItIsSwitchedOff() {
        api.post("/appointments")
                .as(owner)
                .json(with(with(Bodies.newAppointment(), "status", "CONFIRMED"), "day", "2027-01-19"))
                .send()
                .expect(201);
        var silent = with(with(Bodies.newCustomer(), "emailConsent", false), "smsConsent", false);
        car = addCar(
                "CJ 14 STF",
                api.post("/customers").as(owner).json(silent).send().expect(201).id());
        book("2027-01-19", "10:00", "CONFIRMED");
        shops.tellCustomersAbout(owner, "INSPECTION");
        car = addCar("CJ 15 STF", ana);
        book("2027-01-19", "12:00", "CONFIRMED");

        clock.moveTo(Instant.parse("2027-01-18T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(log()).isEmpty();
    }

    /** Of the same customer, before anything has left. */
    @Test
    void namesTheCarThatWasCorrectedWithinFiveMinutes() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        clock.advance(Duration.ofMinutes(1));
        car = addCar("CJ 13 STF", ana);
        move(visit, "2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofMinutes(10));

        assertThat(subjects()).containsExactly("Te așteptăm marți 19.01.2027 la 10:00 cu CJ13STF.");
        assertThat(log()).containsExactly("APPOINTMENT SENT", "APPOINTMENT SKIPPED CHANGED");
    }

    /** They know of the old time, and the same change brings another car. */
    @Test
    void tellsOfAMoveAlsoIfTheCarIsCorrectedAfterIt() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);
        move(visit, "2027-01-20", "11:00", "CONFIRMED");
        clock.advance(Duration.ofMinutes(1));
        car = addCar("CJ 13 STF", ana);
        move(visit, "2027-01-20", "11:00", "CONFIRMED");
        send(Duration.ofMinutes(10));

        assertThat(subjects()).containsExactly("Programarea pentru CJ13STF s-a mutat pe miercuri 20.01.2027 la 11:00.");
    }

    @Test
    void tellsTheCustomerWhoWasCorrectedWithinFiveMinutesAndNotTheOther() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        clock.advance(Duration.ofMinutes(1));
        String right = Bodies.newEmail();
        car = addCar("CJ 13 STF", shops.addCustomerWithEmail(owner, right));
        move(visit, "2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofMinutes(10));

        assertThat(mailbox.unopened(right)).hasSize(1);
        assertThat(subjects()).isEmpty();
    }

    /** The car was noted for the wrong person. Its appointments follow, and so does what they bring. */
    @Test
    void tellsTheCustomerToWhomTheCarWasCorrected() {
        book("2027-01-19", "10:00", "CONFIRMED");
        clock.advance(Duration.ofMinutes(1));
        String right = Bodies.newEmail();
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(Bodies.ownerChange(shops.addCustomerWithEmail(owner, right), "CORRECTION", 0))
                .send()
                .expect(200);
        send(Duration.ofMinutes(10));

        assertThat(mailbox.unopened(right)).hasSize(1);
        assertThat(subjects()).isEmpty();
        assertThat(log()).containsExactly("APPOINTMENT SENT", "APPOINTMENT SKIPPED CHANGED");
    }

    /** At 21:00. The notice would leave at 9:00, and the customer stands at the door at 8:30, so somebody has to call. */
    @Test
    void promisesNoNoticeThatWouldComeTooLate() {
        UUID known = book("2027-01-13", "08:30", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);
        clock.moveTo(Instant.parse("2027-01-12T19:00:00Z"));

        move(known, "2027-01-13", "08:30", "CANCELLED");
        book("2027-01-13", "09:00", "CONFIRMED");
        assertThat(log()).containsExactly("APPOINTMENT SENT");

        // One minute more, and it still helps.
        book("2027-01-13", "09:01", "CONFIRMED");
        assertThat(log()).containsExactly("APPOINTMENT WAITING", "APPOINTMENT SENT");
    }

    /** The new time is worth saying, although somebody has to call about the old one. */
    @Test
    void announcesAMoveAwayFromATimeThatWillHavePassed() {
        UUID visit = book("2027-01-13", "08:30", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);
        clock.moveTo(Instant.parse("2027-01-12T19:00:00Z"));
        move(visit, "2027-01-13", "15:00", "CONFIRMED");
        move(visit, "2027-01-14", "15:00", "CONFIRMED");
        assertThat(api.get("/messages?status=WAITING")
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("items")
                        .get(0)
                        .get("aboutOn")
                        .stringValue())
                .isEqualTo("2027-01-14");

        clock.moveTo(Instant.parse("2027-01-13T07:00:00Z"));
        messenger.send();
        assertThat(subjects()).containsExactly("Programarea pentru CJ12STF s-a mutat pe joi 14.01.2027 la 15:00.");
    }

    /** It waited for the new time, and there is nothing left that would come in time. */
    @Test
    void dropsAWaitingNoticeAsSoonAsItWouldComeTooLate() {
        UUID visit = book("2027-01-13", "08:30", "CONFIRMED");
        send(Duration.ofMinutes(6));
        mailbox.next(email);
        clock.moveTo(Instant.parse("2027-01-12T19:00:00Z"));
        move(visit, "2027-01-13", "15:00", "CONFIRMED");
        move(visit, "2027-01-13", "15:00", "CANCELLED");

        assertThat(log()).containsExactly("APPOINTMENT SKIPPED CHANGED", "APPOINTMENT SENT");
    }

    /** Nobody has sent anything for three days. The customer still knows nothing, so it is no change. */
    @Test
    void givesUpANoticeThatNobodyHasSentInTime() {
        book("2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofDays(3));

        assertThat(subjects()).isEmpty();
        assertThat(log()).containsExactly("APPOINTMENT FAILED GAVE_UP");
    }

    /** Ana was reminded, and then it was Dan's all along. Nothing waits for him, because the shop was silent just then. */
    @Test
    void remindsTheRightCustomerAlthoughTheOneBeforeWasReminded() {
        UUID visit = book("2027-01-20", "15:00", "CONFIRMED");
        clock.moveTo(Instant.parse("2027-01-19T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        String right = Bodies.newEmail();
        owner = shops.signIn(owner.email(), owner.password());
        shops.tellCustomersAbout(owner);
        car = addCar("CJ 13 STF", shops.addCustomerWithEmail(owner, right));
        move(visit, "2027-01-20", "15:00", "CONFIRMED");
        shops.tellCustomersAbout(owner, "APPOINTMENT");

        clock.moveTo(Instant.parse("2027-01-19T12:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(right)).hasSize(1);
    }

    /** A message is no change by a colleague, so nobody's open form is refused because of it. */
    @Test
    void leavesTheVersionOfTheAppointmentAlone() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        send(Duration.ofMinutes(6));

        assertThat(get(visit).get("version").intValue()).isZero();
        assertThat(jdbc.sql("SELECT announced_starts_at FROM appointments WHERE id = ?")
                        .param(visit)
                        .query(OffsetDateTime.class)
                        .single()
                        .toInstant())
                .isEqualTo("2027-01-19T08:00:00Z");
    }

    @Test
    void showsWhatWasSaidAboutOneAppointment() {
        UUID visit = book("2027-01-19", "10:00", "CONFIRMED");
        book("2027-01-19", "12:00", "CONFIRMED");
        send(Duration.ofMinutes(6));

        ApiResponse messages =
                api.get("/messages?appointmentId=" + visit).as(owner).send().expect(200);

        assertThat(messages.json().get("totalItems").intValue()).isOne();
        assertThat(messages.json().get("items").get(0).get("aboutOn").stringValue())
                .isEqualTo("2027-01-19");
    }

    private JsonNode get(UUID visit) {
        return api.get("/appointments/" + visit).as(owner).send().expect(200).json();
    }

    private void send(Duration later) {
        clock.advance(later);
        messenger.send();
    }

    private List<String> subjects() {
        List<Mail> mails = mailbox.unopened(email);
        mails.forEach(mail -> mailbox.next(email));
        return mails.stream().map(Mail::subject).toList();
    }

    /** An hour of our car. */
    private Map<String, Object> visit(String day, String time, String status) {
        String end = "%02d".formatted(Integer.parseInt(time.substring(0, 2)) + 1) + time.substring(2);
        return new HashMap<>(Map.of("day", day, "startTime", time, "endTime", end, "status", status, "vehicleId", car));
    }

    private UUID book(String day, String time, String status) {
        return api.post("/appointments")
                .as(owner)
                .json(visit(day, time, status))
                .send()
                .expect(201)
                .id();
    }

    private void move(UUID visit, String day, String time, String status) {
        change(visit, visit(day, time, status));
    }

    private void change(UUID visit, Map<String, Object> body) {
        owner = shops.signIn(owner.email(), owner.password());
        api.put("/appointments/" + visit)
                .as(owner)
                .json(with(body, "version", get(visit).get("version").intValue()))
                .send()
                .expect(200);
    }

    private UUID addCar(String plate, UUID customer) {
        return api.post("/vehicles")
                .as(owner)
                .json(with(with(newVehicle(), "licensePlate", plate), "customerId", customer))
                .send()
                .expect(201)
                .id();
    }

    /** Newest first. */
    private List<String> log() {
        return jdbc.sql("""
                        SELECT concat_ws(' ', kind, status, reason) FROM customer_messages
                         WHERE shop_id = ? ORDER BY created_at DESC""").param(owner.shopId()).query(String.class).list();
    }
}
