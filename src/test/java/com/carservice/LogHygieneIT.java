package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.carservice.message.Messenger;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Mailbox;
import com.carservice.support.RunningJar;
import com.carservice.support.SentryInbox;
import com.carservice.support.Session;
import com.carservice.support.SharedStorage;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Logs carry ids. They never carry what people typed, not even when something goes wrong. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class LogHygieneIT {

    private static final Map<String, Object> VEHICLE = Map.of(
            "licensePlate", "SM 77 LOG",
            "vin", "VF1KZJUMP12345678",
            "brand", "Citroën",
            "model", "Jumper",
            "notes", "Cheia o are Aurel");

    private static final Map<String, Object> CUSTOMER =
            Map.of("name", "Pătrașcu Aurel", "phone", "0744 909 808", "email", "aurel.patrascu@client.test");

    private static final String FAIL_FOR_THE_VEHICLE =
            "ALTER TABLE vehicles ADD CONSTRAINT ck_vehicles_test CHECK (model <> 'Jumper') NOT VALID";

    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private Messenger messenger;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void keepsWhatPeopleTypeOutOfTheLog(CapturedOutput log) {
        Logger sql = (Logger) LoggerFactory.getLogger("org.hibernate.SQL");
        sql.setLevel(Level.DEBUG);
        try {
            Session owner = shops.registerOwner();
            refuseSignInsAndRegistrations(owner);
            refuseVehicles(owner);
            refuseCustomers(owner);
            List<String> links = useLinks(owner);
            Session phone = reuseRefreshToken(owner);
            api.get("/vehicles?q=Aurel").as(owner).send().expect(200);
            api.get("/customers?q=Aurel").as(owner).send().expect(200);
            api.get("/search?q=Aurel").as(owner).send().expect(200);
            handleFiles(owner);
            links.addAll(openSharedReports(owner));
            links.addAll(openMessageLinks(owner));
            api.get("/clients/Aurel").as(owner).send().expectError(404, "NOT_FOUND");

            assertClean(log, owner);
            assertClean(log, phone);
            assertThat(log).doesNotContain(links).doesNotContain("X-Amz-Signature", "Aurel.jpg");
            assertThat(log).contains("The storage did not take a file");
            assertThat(log).contains("search_key(?)", "an old refresh token came back");
        } finally {
            sql.setLevel(null);
        }
    }

    /** PostgreSQL describes the whole row in the error, and that error is logged with its stack trace. */
    @Test
    void keepsTheRowOutOfAnUnexpectedError(CapturedOutput log) {
        Session owner = shops.registerOwner();
        jdbc.sql(FAIL_FOR_THE_VEHICLE).update();
        try {
            api.post("/vehicles").as(owner).json(VEHICLE).send().expectError(500, "INTERNAL_ERROR");
        } finally {
            jdbc.sql("ALTER TABLE vehicles DROP CONSTRAINT ck_vehicles_test").update();
        }

        assertThat(log).containsOnlyOnce("Unexpected error").contains("ck_vehicles_test");
        assertClean(log, owner);
    }

    /**
     * Runs the jar as the image does. Docker does not keep the two streams of a container apart, so a line that is not
     * JSON would break what reads the log. The last variable is one that the Sentry library knows: it sends the log.
     */
    @Test
    void namesTheRequestThatFailedInTheJsonLogAndInTheErrorReport() throws Exception {
        try (var sentry = new SentryInbox();
                var jar = new RunningJar(
                        "json_log",
                        Map.of(
                                "LOGGING_STRUCTURED_FORMAT_CONSOLE",
                                "logstash",
                                "SENTRY_DSN",
                                sentry.dsn(),
                                "SENTRY_LOGS_ENABLED",
                                "true"))) {
            Session owner = jar.shops().registerOwner();
            jar.jdbc().sql(FAIL_FOR_THE_VEHICLE).update();
            ApiResponse failed =
                    jar.api().post("/vehicles").as(owner).json(VEHICLE).send().expectError(500, "INTERNAL_ERROR");
            jar.api().get("/vehicles?q=Aurel").as(owner).send().expect(200);

            String report = sentry.next();
            List<String> log = jar.log();

            String requestId = failed.header("X-Request-Id");
            assertThat(report)
                    .contains("DataIntegrityViolationException", "\"tags\":{\"requestId\":\"" + requestId + "\"}");
            assertClean(report, owner);
            assertThat(sentry.rest()).isEmpty();
            assertClean(String.join("\n", log), owner);
            List<JsonNode> lines = log.stream().map(JSON::readTree).toList();
            assertThat(lines)
                    .allSatisfy(line -> assertThat(line.propertyNames())
                            .isSubsetOf(
                                    "@timestamp",
                                    "level",
                                    "message",
                                    "logger_name",
                                    "thread_name",
                                    "requestId",
                                    "stack_trace"));
            assertThat(lines)
                    .filteredOn(line -> line.get("level").stringValue().equals("ERROR"))
                    .singleElement()
                    .satisfies(line -> {
                        assertThat(line.get("requestId").stringValue()).isEqualTo(requestId);
                        assertThat(line.get("stack_trace").stringValue()).contains("ck_vehicles_test");
                    });
        }
    }

    /**
     * Tomcat quotes them when it refuses them, before our code sees them. By itself it does so only for the first of a
     * day, so here it is told to quote each one.
     */
    @Test
    void keepsRequestsThatCannotBeReadOutOfTheLog() throws IOException {
        var quoteEach = Map.of("JDK_JAVA_OPTIONS", "-Dorg.apache.juli.logging.UserDataHelper.CONFIG=INFO_ALL");
        try (var jar = new RunningJar("unreadable", quoteEach)) {
            Session owner = jar.shops().registerOwner();
            String shop = "GET /api/v1/shop HTTP/1.1\nConnection: close\n";

            assertThat(List.of(
                            jar.api().sendRaw("GET /api/v1/vehicles?q=Aurel|0744909808 HTTP/1.1\nHost: localhost"),
                            jar.api().sendRaw(shop + "Host: Aurel|"),
                            jar.api()
                                    .sendRaw(shop + "Host: localhost\nAuthorization: Bearer " + owner.accessToken()
                                            + "\u0001")))
                    .allSatisfy(answer -> assertThat(answer).startsWith("HTTP/1.1 400"));
            // An unreadable cookie is only left out.
            assertThat(jar.api().sendRaw(shop + "Host: localhost\nCookie: refresh_token=" + owner.refreshToken() + ","))
                    .startsWith("HTTP/1.1 401");

            assertClean(String.join("\n", jar.log()), owner);
        }
    }

    private void refuseSignInsAndRegistrations(Session owner) {
        api.post("/auth/login")
                .json(Map.of("email", owner.email(), "password", "gresit-de-tot"))
                .send()
                .expectError(401, "INVALID_CREDENTIALS");
        api.post("/auth/register/confirm")
                .json(Bodies.with(Bodies.newShop("unknown"), "password", "gresit-de-tot"))
                .send()
                .expectError(404, "LINK_NOT_VALID");
        api.post("/auth/register")
                .json(Bodies.registration(owner.email()))
                .send()
                .expect(202);
        assertThat(mailbox.next(owner.email()).subject()).isEqualTo("Ai deja un cont CarService");
        refresh(owner.refreshToken()).expectError(401, "SESSION_ENDED");
    }

    /** @return the session that ends with it */
    private Session reuseRefreshToken(Session owner) {
        Session phone = shops.signInOnMobile(owner.email(), owner.password());
        String next = refresh(phone.refreshToken())
                .expect(200)
                .json()
                .get("refreshToken")
                .stringValue();
        refresh(next).expect(200);
        refresh(phone.refreshToken()).expectError(401, "SESSION_ENDED");
        return phone;
    }

    /** @return what must not be in the log: the tokens, and the addresses they were sent to */
    private List<String> useLinks(Session owner) {
        String newEmail = Bodies.newEmail();
        String invited = Bodies.newEmail();
        Session colleague = shops.addColleague(owner, "MECHANIC");
        String change = shops.askForNewEmail(colleague, newEmail);
        String reset = shops.askForNewPassword(colleague.email());
        String invitation = shops.invite(owner, invited, "MECHANIC");
        api.post("/auth/email-change/confirm")
                .json(Bodies.emailConfirmation(change, "gresit-de-tot"))
                .send()
                .expectError(400, "VALIDATION_FAILED", "password INCORRECT_PASSWORD");
        api.post("/auth/email-change/confirm")
                .json(Bodies.emailConfirmation(change, colleague.password()))
                .send()
                .expect(204);
        api.post("/auth/password-reset/confirm")
                .json(Bodies.passwordReset(reset))
                .send()
                .expectError(404, "LINK_NOT_VALID");
        api.post("/auth/invitations/accept")
                .json(Bodies.acceptance(invitation))
                .send()
                .expect(204);
        return new ArrayList<>(List.of(colleague.email(), newEmail, invited, change, reset, invitation));
    }

    /** @return the tokens of the links, one that works and one that does not */
    private List<String> openSharedReports(Session owner) {
        String token = shops.share(owner, shops.addVehicle(owner));
        String unknown = token.substring(0, 40) + "x".repeat(24);
        for (String page : List.of("/share/report", "/share/report.pdf")) {
            api.post(page).json(Bodies.link(token)).send().expect(200);
            api.post(page).json(Bodies.link(unknown)).send().expectError(404, "LINK_NOT_VALID");
        }
        return List.of(token, unknown);
    }

    /** @return the tokens of the links, one that works and one that does not */
    private List<String> openMessageLinks(Session owner) {
        UUID customer = shops.addCustomer(owner, "Pătrașcu Aurel");
        String token = messenger.sendALink(owner.shopId(), customer, shops.addVehicle(owner, customer));
        String unknown = token.substring(0, 11) + "x".repeat(11);
        for (String action : List.of("lookup", "stop")) {
            api.post("/messages/link/" + action)
                    .json(Bodies.link(unknown))
                    .send()
                    .expectError(404, "LINK_NOT_VALID");
            assertThat(api.post("/messages/link/" + action)
                            .json(Bodies.link(token))
                            .send()
                            .status())
                    .isLessThan(300);
        }
        return List.of(token, unknown);
    }

    private ApiResponse refresh(String token) {
        return api.post("/auth/mobile/refresh").json(Bodies.refresh(token)).send();
    }

    private void refuseVehicles(Session owner) {
        api.post("/vehicles").as(owner).json(VEHICLE).send().expect(201);
        api.post("/vehicles")
                .as(owner)
                .json(VEHICLE)
                .send()
                .expectError(409, "LICENSE_PLATE_TAKEN", "licensePlate TAKEN");
        Map<String, Object> wrong = new HashMap<>(VEHICLE);
        wrong.put("year", "Aurel");
        api.post("/vehicles").as(owner).json(wrong).send().expectError(400, "VALIDATION_FAILED", "year INVALID_FORMAT");
    }

    private void handleFiles(Session owner) {
        UUID car = shops.addVehicle(owner);
        String path = "/uploads/attachments?fileName=Aurel.jpg&vehicleId=" + car;
        api.post(path).as(owner).file("image/jpeg", TestFiles.jpeg()).send().expect(201);
        api.get("/attachments?vehicleId=" + car).as(owner).send().expect(200);
        SharedStorage.whileSilent(() -> api.post(path)
                .as(owner)
                .file("image/jpeg", TestFiles.jpeg())
                .send()
                .expectError(503, "UPLOADS_UNAVAILABLE"));
    }

    private void refuseCustomers(Session owner) {
        api.post("/customers").as(owner).json(CUSTOMER).send().expect(201);
        api.post("/customers")
                .as(owner)
                .json(Bodies.with(CUSTOMER, "preferredChannel", "Aurel"))
                .send()
                .expectError(400, "VALIDATION_FAILED", "preferredChannel INVALID_VALUE");
    }

    private static void assertClean(CharSequence log, Session owner) {
        assertThat(log)
                .doesNotContain(
                        owner.email(),
                        owner.password(),
                        owner.accessToken(),
                        owner.refreshToken(),
                        "gresit-de-tot",
                        "SM 77 LOG",
                        "SM77LOG",
                        "VF1KZJUMP12345678",
                        "Aurel",
                        "aurel",
                        "0744 909 808",
                        "0744909808");
    }
}
