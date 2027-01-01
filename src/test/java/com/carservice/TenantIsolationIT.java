package com.carservice;

import static com.carservice.support.Bodies.acceptance;
import static com.carservice.support.Bodies.accountDeletion;
import static com.carservice.support.Bodies.appointmentChange;
import static com.carservice.support.Bodies.closure;
import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.customerChange;
import static com.carservice.support.Bodies.emailChange;
import static com.carservice.support.Bodies.emailConfirmation;
import static com.carservice.support.Bodies.erasure;
import static com.carservice.support.Bodies.invitation;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.maintenance;
import static com.carservice.support.Bodies.newAppointment;
import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.newShareLink;
import static com.carservice.support.Bodies.newShop;
import static com.carservice.support.Bodies.newTemplate;
import static com.carservice.support.Bodies.newTimeOff;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.ownChange;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.passwordChange;
import static com.carservice.support.Bodies.passwordReset;
import static com.carservice.support.Bodies.pushDevice;
import static com.carservice.support.Bodies.refresh;
import static com.carservice.support.Bodies.settingsChange;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.signIn;
import static com.carservice.support.Bodies.templateChange;
import static com.carservice.support.Bodies.vehicleChange;
import static com.carservice.support.Bodies.vinCheck;
import static com.carservice.support.Bodies.with;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.carservice.message.Messenger;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiClient.Call;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.RegisteredEndpoints;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import com.carservice.tenancy.Role;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import com.carservice.vehicle.VehicleRepository;
import java.nio.ByteBuffer;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Works in one shop with everything another shop has: its ids, its plate, the names of its customers. The answer has
 * to be the one for something that does not exist, and no row of the other shop may change. An endpoint without a
 * case, or an id it accepts without one, fails the build.
 */
@IntegrationTest
@TestInstance(Lifecycle.PER_CLASS)
class TenantIsolationIT {

    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    /** Endpoints that take nothing a shop owns, and why that is enough. */
    private static final Map<String, String> NOTHING_TO_BORROW = Map.of(
            "GET /health", "asks the database for nothing but an answer",
            "GET /features", "says what is switched off for all shops",
            "GET /legal/{document}", "is the same for everybody",
            "GET /auth/csrf", "sets a random cookie and reads no data",
            "POST /auth/register", "always asks for a shop of its own",
            "POST /auth/password-reset", "gives every address the same answer, and mails only the address itself",
            "POST /auth/login", "the shop follows from the account whose password is proven",
            "POST /auth/mobile/login", "the shop follows from the account whose password is proven");

    /**
     * Any key may be new in this shop, also one that the other has used. RequestKeyIT looks at what it does here. Types and an
     * appointment that do not exist are left out of a job. MaintenanceIT and AppointmentsOfJobsIT compare those of another
     * shop with made-up ones.
     */
    private static final Map<String, Set<String>> IDS_THAT_NAME_NOTHING = Map.of(
            "POST /customers", Set.of("idempotencyKey"),
            "POST /appointments", Set.of("idempotencyKey"),
            "POST /time-off", Set.of("idempotencyKey"),
            "POST /vehicles", Set.of("idempotencyKey"),
            "POST /service-records", Set.of("idempotencyKey", "jobTemplateIds", "appointmentId"),
            "PUT /service-records/{id}", Set.of("idempotencyKey", "jobTemplateIds"),
            "POST /uploads/attachments", Set.of("idempotencyKey"));

    /** What a request can borrow from a shop. */
    private record Belongings(
            UUID shop,
            UUID user,
            UUID invitation,
            UUID session,
            UUID customer,
            UUID vehicle,
            UUID work,
            UUID template,
            UUID file,
            UUID shareLink,
            UUID appointment,
            UUID timeOff,
            String email,
            String plate,
            String vin,
            String customerName) {}

    /** @param id the input that holds an id of the other shop, or null if it is something else of theirs */
    private record Borrowing(String endpoint, String id, String answer, Function<Belongings, Call> request) {

        @Override
        public String toString() {
            return endpoint + (id == null ? "" : ", their " + id);
        }
    }

    /** A request that has to work, and only on the caller's own data. */
    private record Own(String endpoint, int status, Function<Mine, Call> request) {

        @Override
        public String toString() {
            return endpoint;
        }
    }

    private record Mine(Session owner, UUID customer, UUID vehicle, UUID work) {}

    /** From links in emails to us that nobody has used. */
    private record Tokens(
            String registration, String password, String email, String invitation, String share, String message) {}

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RegisteredEndpoints endpoints;

    @Autowired
    private VehicleRepository vehicles;

    @Autowired
    private UserRepository users;

    @Autowired
    private JdbcClient jdbc;

    private final Belongings nobodys = new Belongings(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            newEmail(),
            "B99NIM",
            "WVWZZZ1KZAW000999",
            "Nimeni");

    private Belongings theirs;
    private Mine mine;
    private UUID myTemplate;
    private UUID myAppointment;
    private Session myPhone;
    private Tokens tokens;

    @BeforeAll
    void openTwoShops() {
        Session stranger = shops.registerOwner();
        Session theirMechanic = shops.addColleague(stranger, "MECHANIC");
        UUID customer = shops.addCustomer(stranger, "Străinescu Pavel");
        // Due, so that it would be in the list of whom to call.
        Map<String, Object> car =
                with(with(newVehicle(), "customerId", customer), "inspectionExpiresOn", LocalDate.now());
        UUID vehicle =
                api.post("/vehicles").as(stranger).json(car).send().expect(201).id();
        theirs = new Belongings(
                stranger.shopId(),
                theirMechanic.userId(),
                invitationOf(stranger),
                sessionOf(theirMechanic),
                customer,
                vehicle,
                shops.addWork(theirMechanic, vehicle),
                shops.addTemplate(stranger),
                shops.addFile(theirMechanic, vehicle),
                shareLinkOf(stranger, vehicle),
                appointmentOf(stranger, theirMechanic, vehicle),
                shops.addTimeOff(stranger),
                theirMechanic.email(),
                car.get("licensePlate").toString().replace(" ", ""),
                car.get("vin").toString(),
                "Pavel");
        messenger.sendALink(stranger.shopId(), customer, vehicle);
        mine = openShop();
        myTemplate = shops.addTemplate(mine.owner());
        myAppointment = shops.addAppointment(mine.owner());
        Session colleague = shops.addColleague(mine.owner(), "MECHANIC");
        tokens = new Tokens(
                shops.askForShop(newEmail()),
                shops.askForNewPassword(mine.owner().email()),
                shops.askForNewEmail(colleague, newEmail()),
                shops.invite(mine.owner(), newEmail(), "MECHANIC"),
                shops.share(mine.owner(), mine.vehicle()),
                messenger.sendALink(mine.owner().shopId(), mine.customer(), mine.vehicle()));
        myPhone = shops.signInOnMobile(mine.owner().email(), mine.owner().password());
    }

    /**
     * Work first and people last, and of each what reads before what changes: if a change ever gets through, it must
     * not hide what the next cases look for.
     */
    private List<Borrowing> borrowings() {
        return List.of(
                new Borrowing(
                        "GET /service-records/{id}",
                        "id",
                        "SERVICE_RECORD_NOT_FOUND",
                        their -> api.get("/service-records/" + their.work())),
                new Borrowing(
                        "GET /service-records",
                        "vehicleId",
                        "empty page",
                        their -> api.get("/service-records?vehicleId=" + their.vehicle())),
                new Borrowing(
                        "GET /service-records",
                        "mechanicId",
                        "empty page",
                        their -> api.get("/service-records?mechanicId=" + their.user())),
                new Borrowing(
                        "GET /service-records",
                        "customerId",
                        "empty page",
                        their -> api.get("/service-records?customerId=" + their.customer())),
                new Borrowing(
                        "GET /service-records",
                        null,
                        "empty page",
                        their -> api.get("/service-records?q=" + their.customerName())),
                new Borrowing(
                        "PUT /service-records/{id}",
                        "id",
                        "SERVICE_RECORD_NOT_FOUND",
                        their -> api.put("/service-records/" + their.work())
                                .json(workChange(mine.owner().userId(), 0))),
                new Borrowing(
                        "PUT /service-records/{id}",
                        "mechanicId",
                        "USER_NOT_FOUND",
                        their -> api.put("/service-records/" + mine.work()).json(workChange(their.user(), 0))),
                new Borrowing(
                        "DELETE /service-records/{id}",
                        "id",
                        "SERVICE_RECORD_NOT_FOUND",
                        their -> api.delete("/service-records/" + their.work())),
                new Borrowing(
                        "POST /service-records",
                        "vehicleId",
                        "VEHICLE_NOT_FOUND",
                        their -> api.post("/service-records")
                                .json(newWork(their.vehicle(), mine.owner().userId()))),
                new Borrowing(
                        "POST /service-records",
                        "mechanicId",
                        "USER_NOT_FOUND",
                        their -> api.post("/service-records").json(newWork(mine.vehicle(), their.user()))),
                new Borrowing(
                        "GET /appointments/{id}",
                        "id",
                        "APPOINTMENT_NOT_FOUND",
                        their -> api.get("/appointments/" + their.appointment())),
                new Borrowing(
                        "GET /appointments",
                        "mechanicId",
                        "empty calendar",
                        their -> api.get(yearOfAppointments() + "&mechanicId=" + their.user())),
                new Borrowing(
                        "GET /appointments",
                        "vehicleId",
                        "empty calendar",
                        their -> api.get(yearOfAppointments() + "&vehicleId=" + their.vehicle())),
                new Borrowing(
                        "POST /appointments",
                        "mechanicId",
                        "USER_NOT_FOUND",
                        their -> api.post("/appointments").json(with(newAppointment(), "mechanicId", their.user()))),
                new Borrowing(
                        "POST /appointments",
                        "vehicleId",
                        "VEHICLE_NOT_FOUND",
                        their -> api.post("/appointments").json(with(newAppointment(), "vehicleId", their.vehicle()))),
                new Borrowing(
                        "PUT /appointments/{id}",
                        "id",
                        "APPOINTMENT_NOT_FOUND",
                        their -> api.put("/appointments/" + their.appointment()).json(appointmentChange(0))),
                new Borrowing(
                        "PUT /appointments/{id}",
                        "mechanicId",
                        "USER_NOT_FOUND",
                        their -> api.put("/appointments/" + myAppointment)
                                .json(with(appointmentChange(0), "mechanicId", their.user()))),
                new Borrowing(
                        "PUT /appointments/{id}",
                        "vehicleId",
                        "VEHICLE_NOT_FOUND",
                        their -> api.put("/appointments/" + myAppointment)
                                .json(with(appointmentChange(0), "vehicleId", their.vehicle()))),
                new Borrowing(
                        "POST /time-off",
                        "mechanicId",
                        "USER_NOT_FOUND",
                        their -> api.post("/time-off").json(with(newTimeOff(), "mechanicId", their.user()))),
                new Borrowing(
                        "DELETE /time-off/{id}",
                        "id",
                        "TIME_OFF_NOT_FOUND",
                        their -> api.delete("/time-off/" + their.timeOff())),
                new Borrowing(
                        "GET /vehicles/{id}/report.pdf",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.get("/vehicles/" + their.vehicle() + "/report.pdf")),
                new Borrowing(
                        "GET /service-records/{id}/report.pdf",
                        "id",
                        "SERVICE_RECORD_NOT_FOUND",
                        their -> api.get("/service-records/" + their.work() + "/report.pdf")),
                new Borrowing(
                        "GET /share-links",
                        "vehicleId",
                        "empty page",
                        their -> api.get("/share-links?vehicleId=" + their.vehicle())),
                new Borrowing(
                        "POST /share-links",
                        "vehicleId",
                        "VEHICLE_NOT_FOUND",
                        their -> api.post("/share-links").json(newShareLink(their.vehicle()))),
                new Borrowing(
                        "POST /share-links",
                        "serviceRecordId",
                        "SERVICE_RECORD_NOT_FOUND",
                        their -> api.post("/share-links")
                                .json(with(newShareLink(mine.vehicle()), "serviceRecordId", their.work()))),
                new Borrowing(
                        "DELETE /share-links/{id}",
                        "id",
                        "SHARE_LINK_NOT_FOUND",
                        their -> api.delete("/share-links/" + their.shareLink())),
                new Borrowing(
                        "POST /share/report",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/share/report").json(link(movedTo(their.shop(), tokens.share())))),
                new Borrowing(
                        "POST /share/report.pdf",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/share/report.pdf").json(link(movedTo(their.shop(), tokens.share())))),
                new Borrowing(
                        "GET /attachments",
                        "vehicleId",
                        "empty page",
                        their -> api.get("/attachments?vehicleId=" + their.vehicle())),
                new Borrowing(
                        "GET /attachments",
                        "serviceRecordId",
                        "empty page",
                        their -> api.get(
                                "/attachments?vehicleId=" + mine.vehicle() + "&serviceRecordId=" + their.work())),
                new Borrowing(
                        "DELETE /attachments/{id}",
                        "id",
                        "ATTACHMENT_NOT_FOUND",
                        their -> api.delete("/attachments/" + their.file())),
                new Borrowing(
                        "POST /uploads/attachments",
                        "vehicleId",
                        "VEHICLE_NOT_FOUND",
                        their -> api.post("/uploads/attachments?fileName=x.jpg&vehicleId=" + their.vehicle())
                                .file("image/jpeg", TestFiles.jpeg())),
                new Borrowing(
                        "POST /uploads/attachments",
                        "serviceRecordId",
                        "SERVICE_RECORD_NOT_FOUND",
                        their -> api.post("/uploads/attachments?fileName=x.jpg&vehicleId=" + mine.vehicle()
                                        + "&serviceRecordId=" + their.work())
                                .file("image/jpeg", TestFiles.jpeg())),
                new Borrowing(
                        "GET /job-templates/{id}",
                        "id",
                        "JOB_TEMPLATE_NOT_FOUND",
                        their -> api.get("/job-templates/" + their.template())),
                new Borrowing(
                        "PUT /job-templates/{id}",
                        "id",
                        "JOB_TEMPLATE_NOT_FOUND",
                        their -> api.put("/job-templates/" + their.template()).json(templateChange(0))),
                new Borrowing(
                        "DELETE /job-templates/{id}",
                        "id",
                        "JOB_TEMPLATE_NOT_FOUND",
                        their -> api.delete("/job-templates/" + their.template())),
                new Borrowing(
                        "GET /vehicles/{id}/maintenance",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.get("/vehicles/" + their.vehicle() + "/maintenance")),
                new Borrowing(
                        "PUT /vehicles/{id}/maintenance/{jobTemplateId}",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.put("/vehicles/" + their.vehicle() + "/maintenance/" + myTemplate)
                                .json(maintenance())),
                new Borrowing(
                        "PUT /vehicles/{id}/maintenance/{jobTemplateId}",
                        "jobTemplateId",
                        "JOB_TEMPLATE_NOT_FOUND",
                        their -> api.put("/vehicles/" + mine.vehicle() + "/maintenance/" + their.template())
                                .json(maintenance())),
                new Borrowing(
                        "DELETE /vehicles/{id}/maintenance/{jobTemplateId}",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.delete("/vehicles/" + their.vehicle() + "/maintenance/" + myTemplate)),
                new Borrowing(
                        "DELETE /vehicles/{id}/maintenance/{jobTemplateId}",
                        "jobTemplateId",
                        "MAINTENANCE_NOT_FOUND",
                        their -> api.delete("/vehicles/" + mine.vehicle() + "/maintenance/" + their.template())),
                new Borrowing(
                        "GET /appointments/{id}/outlook",
                        "id",
                        "APPOINTMENT_NOT_FOUND",
                        their -> api.get("/appointments/" + their.appointment() + "/outlook")),
                new Borrowing(
                        "GET /vehicles/{id}/outlook",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.get("/vehicles/" + their.vehicle() + "/outlook")),
                new Borrowing(
                        "GET /customers/{id}/reach",
                        "id",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.get("/customers/" + their.customer() + "/reach")),
                new Borrowing(
                        "POST /vehicles/{id}/told",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.post("/vehicles/" + their.vehicle() + "/told")),
                new Borrowing(
                        "GET /messages",
                        "customerId",
                        "empty page",
                        their -> api.get("/messages?customerId=" + their.customer())),
                new Borrowing(
                        "GET /messages",
                        "appointmentId",
                        "empty page",
                        their -> api.get("/messages?appointmentId=" + their.appointment())),
                new Borrowing(
                        "GET /messages",
                        "vehicleId",
                        "empty page",
                        their -> api.get("/messages?vehicleId=" + their.vehicle())),
                // The token names no shop. With one letter of another it is nobody's.
                new Borrowing(
                        "POST /messages/link/lookup",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/messages/link/lookup").json(link("x" + tokens.message()))),
                new Borrowing(
                        "POST /messages/link/stop",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/messages/link/stop").json(link("x" + tokens.message()))),
                new Borrowing(
                        "GET /search", null, "nothing found", their -> api.get("/search?q=" + their.customerName())),
                new Borrowing("GET /search", null, "nothing found", their -> api.get("/search?q=" + their.plate())),
                new Borrowing(
                        "GET /audit-log",
                        "subjectId",
                        "empty page",
                        their -> api.get("/audit-log?subjectId=" + their.vehicle())),
                new Borrowing(
                        "GET /audit-log",
                        "userId",
                        "empty page",
                        their -> api.get("/audit-log?userId=" + their.user())),
                new Borrowing(
                        "GET /vehicles/{id}",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.get("/vehicles/" + their.vehicle())),
                new Borrowing(
                        "GET /vehicles", null, "empty page", their -> api.get("/vehicles?q=" + their.customerName())),
                new Borrowing("GET /vehicles", null, "empty page", their -> api.get("/vehicles?q=" + their.plate())),
                new Borrowing(
                        "GET /vehicles",
                        "customerId",
                        "empty page",
                        their -> api.get("/vehicles?customerId=" + their.customer())),
                new Borrowing(
                        "POST /vehicles",
                        "customerId",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.post("/vehicles").json(with(newVehicle(), "customerId", their.customer()))),
                new Borrowing(
                        "PUT /vehicles/{id}",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.put("/vehicles/" + their.vehicle()).json(vehicleChange(0))),
                new Borrowing(
                        "PUT /vehicles/{id}/customer",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.put("/vehicles/" + their.vehicle() + "/customer")
                                .json(ownerChange(mine.customer(), "CORRECTION", 0))),
                new Borrowing(
                        "PUT /vehicles/{id}/customer",
                        "customerId",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.put("/vehicles/" + mine.vehicle() + "/customer")
                                .json(ownerChange(their.customer(), "CORRECTION", 0))),
                new Borrowing(
                        "DELETE /vehicles/{id}",
                        "id",
                        "VEHICLE_NOT_FOUND",
                        their -> api.delete("/vehicles/" + their.vehicle())),
                new Borrowing(
                        "GET /customers/{id}",
                        "id",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.get("/customers/" + their.customer())),
                new Borrowing(
                        "GET /customers", null, "empty page", their -> api.get("/customers?q=" + their.customerName())),
                new Borrowing(
                        "PUT /customers/{id}",
                        "id",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.put("/customers/" + their.customer()).json(customerChange(0))),
                new Borrowing(
                        "POST /customers/{id}/archive",
                        "id",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.post("/customers/" + their.customer() + "/archive")),
                new Borrowing(
                        "POST /customers/{id}/restore",
                        "id",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.post("/customers/" + their.customer() + "/restore")),
                new Borrowing(
                        "GET /customers/{id}/export",
                        "id",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.get("/customers/" + their.customer() + "/export")),
                new Borrowing(
                        "GET /customers/{id}/erasure",
                        "id",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.get("/customers/" + their.customer() + "/erasure")),
                new Borrowing(
                        "POST /customers/{id}/erasure",
                        "id",
                        "CUSTOMER_NOT_FOUND",
                        their -> api.post("/customers/" + their.customer() + "/erasure")
                                .json(erasure(mine.owner().password()))),
                new Borrowing("GET /users/{id}", "id", "USER_NOT_FOUND", their -> api.get("/users/" + their.user())),
                new Borrowing(
                        "PUT /users/{id}",
                        "id",
                        "USER_NOT_FOUND",
                        their -> api.put("/users/" + their.user()).json(colleagueChange(0))),
                new Borrowing(
                        "DELETE /users/{id}", "id", "USER_NOT_FOUND", their -> api.delete("/users/" + their.user())),
                new Borrowing(
                        "DELETE /invitations/{id}",
                        "id",
                        "INVITATION_NOT_FOUND",
                        their -> api.delete("/invitations/" + their.invitation())),
                new Borrowing(
                        "POST /auth/register/lookup",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/auth/register/lookup")
                                .json(link(movedTo(their.shop(), tokens.registration())))),
                new Borrowing(
                        "POST /auth/register/confirm",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/auth/register/confirm")
                                .json(newShop(movedTo(their.shop(), tokens.registration())))),
                new Borrowing(
                        "POST /auth/password-reset/confirm",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/auth/password-reset/confirm")
                                .json(passwordReset(movedTo(their.shop(), tokens.password())))),
                new Borrowing(
                        "POST /auth/email-change/lookup",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/auth/email-change/lookup")
                                .json(link(movedTo(their.shop(), tokens.email())))),
                new Borrowing(
                        "POST /auth/email-change/confirm",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/auth/email-change/confirm")
                                .json(emailConfirmation(movedTo(their.shop(), tokens.email()), TestShops.PASSWORD))),
                new Borrowing(
                        "POST /auth/invitations/lookup",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/auth/invitations/lookup")
                                .json(link(movedTo(their.shop(), tokens.invitation())))),
                new Borrowing(
                        "POST /auth/invitations/accept",
                        null,
                        "LINK_NOT_VALID",
                        their -> api.post("/auth/invitations/accept")
                                .json(acceptance(movedTo(their.shop(), tokens.invitation())))),
                new Borrowing(
                        "POST /auth/refresh",
                        null,
                        "SESSION_ENDED",
                        their -> api.post("/auth/refresh")
                                .cookie("refresh_token", movedTo(their.shop(), mine.owner()))
                                .csrf()),
                new Borrowing(
                        "POST /auth/logout",
                        null,
                        "nothing",
                        their -> api.post("/auth/logout")
                                .cookie("refresh_token", movedTo(their.shop(), mine.owner()))
                                .csrf()),
                new Borrowing(
                        "POST /auth/logout",
                        "sessionId",
                        "nothing",
                        their -> api.post("/auth/logout?sessionId=" + their.session())
                                .cookie("refresh_token", mine.owner().refreshToken())
                                .csrf()),
                new Borrowing(
                        "POST /auth/mobile/refresh",
                        null,
                        "SESSION_ENDED",
                        their -> api.post("/auth/mobile/refresh").json(refresh(movedTo(their.shop(), myPhone)))),
                new Borrowing(
                        "POST /auth/mobile/logout",
                        null,
                        "nothing",
                        their -> api.post("/auth/mobile/logout").json(refresh(movedTo(their.shop(), myPhone)))));
    }

    @ParameterizedTest
    @MethodSource("borrowings")
    void answersAsIfItDidNotExist(Borrowing borrowing) {
        List<String> before = allRows();

        ApiResponse answer = send(borrowing, theirs);

        switch (borrowing.answer()) {
            case "nothing" -> answer.expect(204);
            case "empty page" ->
                assertThat(answer.expect(200).text()).as(answer.request()).contains("\"items\":[]", "\"totalItems\":0");
            case "empty calendar" ->
                assertThat(answer.expect(200).text())
                        .as(answer.request())
                        .contains("\"appointments\":[],\"timeOff\":[]");
            case "nothing found" ->
                assertThat(answer.expect(200).text())
                        .isEqualTo("{\"customers\":[],\"vehicles\":[],\"serviceRecords\":[]}");
            case "SESSION_ENDED" -> answer.expectError(401, "SESSION_ENDED");
            default -> answer.expectError(404, borrowing.answer());
        }
        assertThat(answer.textWithoutRequestId())
                .isEqualTo(send(borrowing, nobodys).textWithoutRequestId());
        assertThat(allRows()).isEqualTo(before);
    }

    private List<Own> own() {
        return List.of(
                new Own("GET /users/me", 200, me -> api.get("/users/me")),
                new Own(
                        "PUT /users/me/password",
                        204,
                        me -> api.put("/users/me/password")
                                .json(passwordChange(me.owner().password(), "alta-cheie-dinamometrica"))),
                new Own("POST /users/me/deletion", 204, me -> {
                    shops.addColleague(me.owner(), "OWNER");
                    return api.post("/users/me/deletion")
                            .json(accountDeletion(me.owner().password()));
                }),
                // The address of a phone names nobody. PushIT moves one from shop to shop.
                new Own(
                        "PUT /users/me/push-device",
                        204,
                        me -> api.put("/users/me/push-device").json(pushDevice("IOS", newEmail()))),
                new Own("DELETE /users/me/push-device", 204, me -> api.delete("/users/me/push-device")),
                new Own("GET /users", 200, me -> api.get("/users")),
                new Own("PUT /shop/terms", 409, me -> api.put("/shop/terms").json(Map.of("version", "2027-02-01"))),
                new Own("PUT /users/me", 200, me -> api.put("/users/me").json(ownChange(0))),
                new Own(
                        "POST /users/me/email-change",
                        202,
                        // An address of another shop gets the same answer as a free one.
                        me -> api.post("/users/me/email-change")
                                .json(emailChange(theirs.email(), me.owner().password()))),
                new Own("GET /invitations", 200, me -> {
                    invitationOf(me.owner());
                    return api.get("/invitations");
                }),
                new Own("POST /invitations", 201, me -> api.post("/invitations").json(invitation(theirs.email()))),
                new Own("GET /shop", 200, me -> api.get("/shop")),
                new Own("PUT /shop", 200, me -> api.put("/shop").json(shopChange(0))),
                new Own("GET /shop/settings", 200, me -> api.get("/shop/settings")),
                new Own("GET /shop/settings/messages", 200, me -> api.get("/shop/settings/messages")),
                new Own(
                        "PUT /shop/settings",
                        200,
                        me -> api.put("/shop/settings").json(settingsChange(-1))),
                new Own("GET /appointments", 200, me -> {
                    shops.addAppointment(me.owner());
                    shops.addTimeOff(me.owner());
                    return api.get(yearOfAppointments());
                }),
                // Their mechanic is busy then, which is no reason here.
                new Own(
                        "POST /appointments",
                        201,
                        me -> api.post("/appointments")
                                .json(with(
                                        with(newAppointment(), "status", "CONFIRMED"),
                                        "mechanicId",
                                        me.owner().userId()))),
                new Own("PUT /uploads/logo", 200, me -> api.put("/uploads/logo").file("image/png", TestFiles.png())),
                new Own("DELETE /shop/logo", 204, me -> api.delete("/shop/logo")),
                new Own(
                        "POST /shop/closure",
                        200,
                        me -> api.post("/shop/closure").json(closure(me.owner().password()))),
                new Own("GET /customers", 200, me -> api.get("/customers")),
                // The same person may be a customer of both.
                new Own(
                        "POST /customers",
                        201,
                        me -> api.post("/customers").json(with(newCustomer(), "name", "Străinescu Pavel"))),
                new Own("GET /vehicles", 200, me -> api.get("/vehicles")),
                // A plate or VIN of another shop is free here.
                new Own("POST /vehicles", 201, me -> api.post("/vehicles").json(theirCar(newVehicle()))),
                // Says nothing about the vehicle of another shop that has this VIN.
                new Own(
                        "POST /vehicles/vin-check",
                        200,
                        me -> api.post("/vehicles/vin-check").json(vinCheck(theirs.vin()))),
                new Own(
                        "PUT /vehicles/{id}",
                        200,
                        me -> api.put("/vehicles/" + me.vehicle()).json(theirCar(vehicleChange(0)))),
                new Own("GET /reminders", 200, me -> {
                    api.put("/vehicles/" + me.vehicle())
                            .as(me.owner())
                            .json(with(vehicleChange(0), "inspectionExpiresOn", LocalDate.now()))
                            .send()
                            .expect(200);
                    return api.get("/reminders");
                }),
                new Own("GET /messages", 200, me -> {
                    messenger.sendALink(me.owner().shopId(), me.customer(), me.vehicle());
                    return api.get("/messages");
                }),
                // Only numbers. NumbersIT compares them with those of a shop that has the same work.
                new Own("GET /today", 200, me -> api.get("/today")),
                new Own("GET /reports/work", 200, me -> api.get("/reports/work?from=2026-01-01&to=2026-12-31")),
                new Own("GET /service-records", 200, me -> api.get("/service-records")),
                new Own("GET /job-templates", 200, me -> {
                    shops.addTemplate(me.owner());
                    return api.get("/job-templates");
                }),
                // A name of another shop is free here.
                new Own(
                        "POST /job-templates",
                        201,
                        me -> api.post("/job-templates").json(with(newTemplate(), "name", nameOfTheirTemplate()))),
                new Own("GET /search", 200, me -> api.get("/search?q=distributia")),
                new Own("GET /offline-copy", 200, me -> {
                    shops.addTemplate(me.owner());
                    return api.get("/offline-copy");
                }),
                new Own("GET /exports/customers.csv", 200, me -> api.get("/exports/customers.csv")),
                new Own("GET /exports/vehicles.csv", 200, me -> api.get("/exports/vehicles.csv")),
                new Own("GET /exports/service-records.csv", 200, me -> api.get("/exports/service-records.csv")),
                new Own("GET /audit-log", 200, me -> api.get("/audit-log?action=SIGNED_IN")));
    }

    @ParameterizedTest
    @MethodSource("own")
    void showsAndChangesOnlyTheShopOfTheSession(Own request) {
        Mine me = openShop();
        List<String> before = rows.of(theirs.shop());

        ApiResponse answer = request.request().apply(me).as(me.owner()).send().expect(request.status());

        String myRows = String.join("\n", rows.of(me.owner().shopId()));
        assertThat(ID.matcher(answer.text()).results().map(MatchResult::group)).allMatch(myRows::contains);
        if (request.endpoint().startsWith("GET ")) {
            // Files have no ids to look for. What a caller has just typed may be in the answer to a change.
            assertThat(answer.text()).doesNotContain(theirs.customerName(), theirs.plate(), theirs.vin());
        }
        if (answer.text().contains("totalItems")) {
            assertThat(answer.json().get("totalItems").longValue()).isEqualTo(1);
        }
        assertThat(rows.of(theirs.shop())).isEqualTo(before);
    }

    /** This thread has neither a session nor a scope, like work handed to another thread or a job that forgot it. */
    @Test
    void findsAndStoresNothingWithoutAShop() {
        var someone = new User(newEmail(), "Nimeni", "hash", Role.OWNER);

        assertThat(vehicles.findById(theirs.vehicle())).isEmpty();
        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> users.save(someone))
                .withMessageContaining("fk_users_shop");
    }

    @Test
    void hasACaseForEveryEndpointAndEveryIdItAccepts() {
        SortedMap<String, SortedSet<String>> covered = new TreeMap<>();
        Stream.concat(NOTHING_TO_BORROW.keySet().stream(), own().stream().map(Own::endpoint))
                .forEach(endpoint -> covered.put(endpoint, new TreeSet<>()));
        for (Borrowing borrowing : borrowings()) {
            SortedSet<String> ids = covered.computeIfAbsent(borrowing.endpoint(), endpoint -> new TreeSet<>());
            if (borrowing.id() != null) {
                ids.add(borrowing.id());
            }
        }

        IDS_THAT_NAME_NOTHING.forEach((endpoint, ids) -> covered.get(endpoint).addAll(ids));

        SortedMap<String, SortedSet<String>> ofShops = endpoints.ids();
        // Nobody of a shop gets into the platform area. AdminIT and RolesIT try each endpoint.
        ofShops.keySet().removeIf(endpoint -> endpoint.contains(" /admin/"));
        assertThat(covered).isEqualTo(ofShops);
    }

    private ApiResponse send(Borrowing borrowing, Belongings from) {
        return borrowing.request().apply(from).as(mine.owner()).send();
    }

    private List<String> allRows() {
        return Stream.concat(
                        rows.of(theirs.shop()).stream(), rows.of(mine.owner().shopId()).stream())
                .toList();
    }

    private UUID invitationOf(Session owner) {
        return api.post("/invitations")
                .as(owner)
                .json(invitation(newEmail()))
                .send()
                .expect(201)
                .id();
    }

    private UUID shareLinkOf(Session owner, UUID vehicle) {
        String id = api.post("/share-links")
                .as(owner)
                .json(newShareLink(vehicle))
                .send()
                .expect(201)
                .json()
                .get("link")
                .get("id")
                .stringValue();
        return UUID.fromString(id);
    }

    private UUID appointmentOf(Session owner, Session mechanic, UUID vehicle) {
        Map<String, Object> confirmed = with(with(newAppointment(), "status", "CONFIRMED"), "vehicleId", vehicle);
        return api.post("/appointments")
                .as(owner)
                .json(with(confirmed, "mechanicId", mechanic.userId()))
                .send()
                .expect(201)
                .id();
    }

    /** With all that the bodies make. */
    private static String yearOfAppointments() {
        return "/appointments?from=" + LocalDate.now() + "&to="
                + LocalDate.now().plusDays(365);
    }

    private UUID sessionOf(Session someone) {
        String id = api.post("/auth/login")
                .json(signIn(someone.email(), someone.password()))
                .send()
                .expect(200)
                .json()
                .get("sessionId")
                .stringValue();
        return UUID.fromString(id);
    }

    private Mine openShop() {
        Session owner = shops.registerOwner();
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        UUID vehicle = shops.addVehicle(owner, customer);
        return new Mine(owner, customer, vehicle, shops.addWork(owner, vehicle));
    }

    private Map<String, Object> theirCar(Map<String, Object> body) {
        return with(with(body, "licensePlate", theirs.plate()), "vin", theirs.vin());
    }

    private String nameOfTheirTemplate() {
        return jdbc.sql("SELECT name FROM job_templates WHERE id = ?")
                .param(theirs.template())
                .query(String.class)
                .single();
    }

    private static String movedTo(UUID shop, Session session) {
        return movedTo(shop, session.refreshToken());
    }

    /** The first 16 bytes of a token name the shop it is looked up in. */
    private static String movedTo(UUID shop, String ofOurs) {
        ByteBuffer token = ByteBuffer.wrap(Base64.getUrlDecoder().decode(ofOurs));
        token.putLong(shop.getMostSignificantBits()).putLong(shop.getLeastSignificantBits());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(token.array());
    }
}
