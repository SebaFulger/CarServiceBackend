package com.carservice.audit;

import static com.carservice.support.Bodies.appointmentChange;
import static com.carservice.support.Bodies.colleagueChange;
import static com.carservice.support.Bodies.customerChange;
import static com.carservice.support.Bodies.emailConfirmation;
import static com.carservice.support.Bodies.invitation;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.ownChange;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.passwordChange;
import static com.carservice.support.Bodies.settingsChange;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.templateChange;
import static com.carservice.support.Bodies.vehicleChange;
import static com.carservice.support.Bodies.with;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiDescription;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.Team;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import com.carservice.tenancy.TenantScope;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class AuditIT {

    private static final List<String> FIELDS = List.of(ApiDescription.contract()
            .get("GET /audit-log, 200 application/json .items [] .changes [] .field: enum")
            .replaceAll("[\\[\\] ]", "")
            .split(","));

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private AuditLogService log;

    @Autowired
    private PlatformTransactionManager transactions;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void tellsTheStoryOfAJobWithoutItsText() {
        Team team = shops.registerTeam();
        UUID vehicle = shops.addVehicle(team.owner());
        UUID work = shops.addWork(team.mechanic(), vehicle);
        api.put("/service-records/" + work)
                .as(team.owner())
                .json(workChange(team.owner().userId(), 0))
                .send()
                .expect(200);
        api.delete("/service-records/" + work).as(team.owner()).send().expect(204);

        List<JsonNode> story = entries(team.owner(), "subjectId=" + work);

        assertThat(story)
                .extracting(entry -> entry.get("action").stringValue())
                .containsExactly("DELETED", "UPDATED", "CREATED");
        JsonNode update = story.get(1);
        assertThat(update.propertyNames())
                .containsExactlyInAnyOrder(
                        "id", "occurredAt", "actor", "user", "action", "subject", "subjectId", "changes");
        assertThat(update.get("actor").stringValue()).isEqualTo("USER");
        assertThat(update.get("subject").stringValue()).isEqualTo("SERVICE_RECORD");
        assertThat(update.get("user").toString())
                .isEqualTo("{\"id\":\"%s\",\"fullName\":\"Ștefan Moldovan\"}"
                        .formatted(team.owner().userId()));
        assertThat(update.get("changes").toString())
                .isEqualTo("""
                        [{"field":"mechanicId","before":"%s","after":"%s"},\
                        {"field":"serviceDate","before":"2026-01-15","after":"2026-01-16"},\
                        {"field":"mileageKm","before":"125000","after":"125010"},\
                        {"field":"description"},\
                        {"field":"lines","before":"2","after":"3"},\
                        {"field":"total","before":"1980.50","after":"2230.00"}]""".formatted(team.mechanic().userId(), team.owner().userId()));
        assertThat(story.get(2).get("user").get("id").stringValue())
                .isEqualTo(team.mechanic().userId().toString());
    }

    @Test
    void keepsTheNameOfAColleagueWhoHasLeft() {
        Team team = shops.registerTeam();
        UUID vehicle = shops.addVehicle(team.mechanic());
        api.delete("/users/" + team.mechanic().userId()).as(team.owner()).send().expect(204);

        JsonNode created = entries(team.owner(), "subjectId=" + vehicle).getFirst();

        assertThat(created.get("user").get("fullName").stringValue()).isEqualTo("Ioana Rusu");
    }

    @Test
    void logsNothingForWhatWasRefusedOrChangedNothing() {
        Session owner = shops.registerOwner();
        var car = vehicleChange(0);
        UUID vehicle = shops.addVehicle(owner);
        api.put("/vehicles/" + vehicle).as(owner).json(car).send().expect(200);
        long before = rowsOf(owner);

        api.put("/vehicles/" + vehicle).as(owner).json(car).send().expectError(409, "STALE_VERSION");
        api.put("/vehicles/" + shops.addVehicle(owner))
                .as(owner)
                .json(car)
                .send()
                .expectError(409, "LICENSE_PLATE_TAKEN", "licensePlate TAKEN");
        api.put("/vehicles/" + vehicle)
                .as(owner)
                .json(with(car, "version", 1))
                .send()
                .expect(200);
        api.put("/users/" + owner.userId())
                .as(owner)
                .json(colleagueChange(0))
                .send()
                .expectError(409, "LAST_OWNER");

        // The one entry is for the second vehicle.
        assertThat(rowsOf(owner)).isEqualTo(before + 1);
    }

    @Test
    void combinesFiltersAndPagesNewestFirst() {
        Team team = shops.registerTeam();
        UUID first = shops.addVehicle(team.owner());
        UUID second = shops.addVehicle(team.mechanic());
        UUID third = shops.addVehicle(team.owner());

        assertThat(subjects(team.owner(), "action=CREATED&size=2"))
                .containsExactly(third.toString(), second.toString());
        assertThat(subjects(team.owner(), "action=CREATED&size=2&page=1")).startsWith(first.toString());
        assertThat(subjects(
                        team.owner(), "action=CREATED&userId=" + team.mechanic().userId()))
                .containsExactly(second.toString());
        assertThat(subjects(team.owner(), "action=DELETED&subjectId=" + first)).isEmpty();
    }

    @Test
    void takesDaysFromTheCalendarOfTheShop() {
        clock.moveTo(Instant.parse("2027-02-28T22:30:00Z"));
        Session owner = shops.registerOwner();
        UUID vehicle = shops.addVehicle(owner);

        // Half past midnight on the first of March in Bucharest.
        assertThat(subjects(owner, "from=2027-03-01&to=2027-03-01&subjectId=" + vehicle))
                .hasSize(1);
        assertThat(subjects(owner, "to=2027-02-28")).isEmpty();
        assertThat(subjects(owner, "from=2027-03-02")).isEmpty();
        api.get("/audit-log?from=2027-03-02&to=2027-03-01")
                .as(owner)
                .send()
                .expectError(400, "VALIDATION_FAILED", "to OUT_OF_RANGE");
        api.get("/audit-log?action=READ")
                .as(owner)
                .send()
                .expectError(400, "VALIDATION_FAILED", "action INVALID_VALUE");
    }

    @Test
    void namesTheFieldsOfPeopleAndTheShopButNotWhatIsInThem() {
        Team team = shops.registerTeam();
        api.put("/shop").as(team.owner()).json(shopChange(0)).send().expect(200);
        api.put("/users/" + team.readOnly().userId())
                .as(team.owner())
                .json(colleagueChange(0))
                .send()
                .expect(200);
        api.put("/users/me/password")
                .as(team.readOnly())
                .json(passwordChange(TestShops.PASSWORD, "alta-cheie-dinamometrica"))
                .send()
                .expect(204);

        assertThat(entries(
                                team.owner(),
                                "action=UPDATED&subjectId=" + team.owner().shopId())
                        .getFirst()
                        .get("changes")
                        .toString())
                .contains("{\"field\":\"name\"}", "{\"field\":\"phone\"}")
                .doesNotContain("Nord", "0700");
        assertThat(entries(
                                team.owner(),
                                "action=UPDATED&subjectId=" + team.readOnly().userId())
                        .getFirst()
                        .get("changes")
                        .toString())
                .isEqualTo(
                        "[{\"field\":\"fullName\"},{\"field\":\"role\",\"before\":\"READ_ONLY\",\"after\":\"MECHANIC\"}]");
        assertThat(entries(team.owner(), "userId=" + team.readOnly().userId()))
                .extracting(entry -> entry.get("action").stringValue())
                .startsWith("PASSWORD_CHANGED", "SIGNED_IN");
    }

    @Test
    void keepsWhetherACustomerAgreedAndNothingElseAboutThem() {
        Session owner = shops.registerOwner();
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        api.put("/customers/" + customer)
                .as(owner)
                .json(with(customerChange(0), "smsConsent", false))
                .send()
                .expect(200);

        assertThat(entries(owner, "action=UPDATED&subjectId=" + customer)
                        .getFirst()
                        .get("changes")
                        .toString())
                .isEqualTo("[{\"field\":\"name\"},{\"field\":\"smsConsent\",\"before\":\"true\",\"after\":\"false\"}]");
    }

    @Test
    void keepsTheReasonForALowerMileageAndTheDaysOfAVehicle() {
        Session owner = shops.registerOwner();
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        UUID vehicle = shops.addVehicle(owner, customer);
        var change = with(vehicleChange(0), "mileageKm", 90_000);
        change.put("inspectionExpiresOn", "2028-05-14");
        api.put("/vehicles/" + vehicle)
                .as(owner)
                .json(with(change, "mileageOverrideReason", "Alt kilometraj la bord"))
                .send()
                .expect(200);

        List<JsonNode> story = entries(owner, "subjectId=" + vehicle);

        JsonNode override = story.getFirst();
        assertThat(override.get("action").stringValue()).isEqualTo("MILEAGE_OVERRIDDEN");
        assertThat(override.get("reason").stringValue()).isEqualTo("Alt kilometraj la bord");
        assertThat(override.get("changes").toString()).isEqualTo("""
                        [{"field":"licensePlate"},{"field":"vin"},\
                        {"field":"mileageKm","before":"125000","after":"90000"},\
                        {"field":"inspectionExpiresOn","before":"2027-05-14","after":"2028-05-14"}]""");
        assertThat(story.getLast().get("changes").toString())
                .contains("{\"field\":\"customerId\",\"after\":\"%s\"}".formatted(customer), "{\"field\":\"notes\"}");
    }

    @Test
    void namesBothOwnersOfAVehicleByTheirIds() {
        Session owner = shops.registerOwner();
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        UUID vehicle = shops.addVehicle(owner, ana);
        api.put("/vehicles/" + vehicle + "/customer")
                .as(owner)
                .json(ownerChange(dan, "TRANSFER", 0))
                .send()
                .expect(200);
        api.put("/vehicles/" + vehicle + "/customer")
                .as(owner)
                .json(ownerChange(dan, "CORRECTION", 1))
                .send()
                .expect(200);

        List<JsonNode> story = entries(owner, "subjectId=" + vehicle);

        // The second time nothing was left to change.
        assertThat(story)
                .extracting(entry -> entry.get("action").stringValue())
                .containsExactly("CUSTOMER_CHANGED", "CREATED");
        assertThat(story.getFirst().get("changes").toString())
                .isEqualTo("[{\"field\":\"customerId\",\"before\":\"%s\",\"after\":\"%s\"}]".formatted(ana, dan));

        api.put("/vehicles/" + vehicle + "/customer")
                .as(owner)
                .json(ownerChange(ana, "CORRECTION", 1))
                .send()
                .expect(200);

        assertThat(subjects(owner, "action=CUSTOMER_CORRECTED")).containsExactly(vehicle.toString());
        assertThat(subjects(owner, "action=CUSTOMER_CHANGED")).containsExactly(vehicle.toString());
    }

    /** Everything that can be changed today, once. An erasure would have nothing to remove from the log. */
    @Test
    void hasAnEntryForEveryChangeAndNothingAboutAPersonInAnyOfThem() {
        Session owner = shops.registerOwner();
        Session colleague = shops.addColleague(owner, "MECHANIC");
        api.put("/shop").as(owner).json(shopChange(0)).send().expect(200);
        UUID invitation = api.post("/invitations")
                .as(owner)
                .json(invitation(newEmail()))
                .send()
                .expect(201)
                .id();
        api.delete("/invitations/" + invitation).as(owner).send().expect(204);
        UUID customer = shops.addCustomer(owner, "Ana Pop");
        UUID vehicle = shops.addVehicle(owner, customer);
        api.put("/customers/" + customer)
                .as(owner)
                .json(customerChange(0))
                .send()
                .expect(200);
        api.post("/customers/" + customer + "/archive").as(owner).send().expect(200);
        api.post("/customers/" + customer + "/restore").as(owner).send().expect(200);
        api.put("/vehicles/" + vehicle).as(owner).json(vehicleChange(0)).send().expect(200);
        api.put("/vehicles/" + vehicle)
                .as(owner)
                .json(with(
                        with(vehicleChange(1), "mileageKm", 90_000), "mileageOverrideReason", "Alt kilometraj la bord"))
                .send()
                .expect(200);
        api.put("/vehicles/" + vehicle + "/customer")
                .as(owner)
                .json(ownerChange(shops.addCustomer(owner, "Dan Rus"), "CORRECTION", 2))
                .send()
                .expect(200);
        UUID template = shops.addTemplate(owner);
        api.delete(shops.addMaintenance(owner, vehicle, template))
                .as(owner)
                .send()
                .expect(204);
        UUID work = shops.addWork(owner, vehicle);
        api.put("/service-records/" + work)
                .as(owner)
                .json(with(workChange(owner.userId(), 0), "jobTemplateIds", List.of(template)))
                .send()
                .expect(200);
        api.delete("/service-records/" + work).as(owner).send().expect(204);
        UUID visit = shops.addAppointment(owner);
        api.put("/appointments/" + visit)
                .as(owner)
                .json(with(with(appointmentChange(0), "vehicleId", vehicle), "mechanicId", colleague.userId()))
                .send()
                .expect(200);
        api.post("/service-records")
                .as(owner)
                .json(with(with(newWork(vehicle, owner.userId()), "appointmentId", visit), "mileageKm", 125_010))
                .send()
                .expect(201);
        api.delete("/time-off/" + shops.addTimeOff(owner)).as(owner).send().expect(204);
        api.put("/shop/settings").as(owner).json(settingsChange(-1)).send().expect(200);
        api.delete("/vehicles/" + vehicle).as(owner).send().expect(204);
        api.put("/job-templates/" + template)
                .as(owner)
                .json(templateChange(0))
                .send()
                .expect(200);
        api.delete("/job-templates/" + template).as(owner).send().expect(204);
        api.put("/users/me").as(colleague).json(ownChange(0)).send().expect(200);
        api.post("/auth/email-change/confirm")
                .json(emailConfirmation(shops.askForNewEmail(colleague, newEmail()), colleague.password()))
                .send()
                .expect(204);
        api.put("/users/me/password")
                .as(owner)
                .json(passwordChange(owner.password(), "alta-cheie-dinamometrica"))
                .send()
                .expect(204);
        api.delete("/users/" + colleague.userId()).as(owner).send().expect(204);

        List<String> log = jdbc.sql("SELECT to_jsonb(e)::text FROM audit_log e WHERE shop_id = ?")
                .param(owner.shopId())
                .query(String.class)
                .list();

        assertThat(jdbc.sql("SELECT DISTINCT action || ' ' || subject_type FROM audit_log WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(String.class)
                        .list())
                .containsExactlyInAnyOrder(
                        "CREATED SHOP",
                        "UPDATED SHOP",
                        "CREATED USER",
                        "INVITATION_ACCEPTED USER",
                        "SIGNED_IN USER",
                        "UPDATED USER",
                        "PASSWORD_CHANGED USER",
                        "EMAIL_CHANGED USER",
                        "DELETED USER",
                        "CREATED INVITATION",
                        "DELETED INVITATION",
                        "CREATED CUSTOMER",
                        "UPDATED CUSTOMER",
                        "ARCHIVED CUSTOMER",
                        "RESTORED CUSTOMER",
                        "CREATED VEHICLE",
                        "UPDATED VEHICLE",
                        "MILEAGE_OVERRIDDEN VEHICLE",
                        "CUSTOMER_CORRECTED VEHICLE",
                        "DELETED VEHICLE",
                        "CREATED SERVICE_RECORD",
                        "UPDATED SERVICE_RECORD",
                        "DELETED SERVICE_RECORD",
                        "CREATED APPOINTMENT",
                        "UPDATED APPOINTMENT",
                        "DELETED APPOINTMENT",
                        "CREATED JOB_TEMPLATE",
                        "UPDATED JOB_TEMPLATE",
                        "DELETED JOB_TEMPLATE");
        // Clients have a word for each. Every body above has all its optional fields.
        assertThat(jdbc.sql("""
                                SELECT DISTINCT change ->> 'field'
                                FROM audit_log, jsonb_array_elements(changes) AS change WHERE shop_id = ?""").param(owner.shopId()).query(String.class).list())
                .hasSizeGreaterThan(50)
                .isSubsetOf(FIELDS);
        assertThat(log)
                .allSatisfy(entry -> assertThat(entry)
                        .doesNotContain(
                                "@",
                                "Nord",
                                "Moldovan",
                                "Rusu",
                                "Ana Pop",
                                "Dan Rus",
                                "Horea",
                                "ora 16",
                                "SMS",
                                "0700 000",
                                "Dacia",
                                "CJ",
                                "UU1KSD",
                                "Cheia",
                                "dCi",
                                "gri",
                                "distribu",
                                "Pomp",
                                "12 luni",
                                "ulei",
                                "Ulei",
                                "Ion Popescu",
                                "Zgomot",
                                "Concediu",
                                "08:30",
                                "6 luni",
                                "Fabricii",
                                "RO12345678",
                                "Garan",
                                "nord.test"));
    }

    /** The next release lets the database take this actor. Here that is only so until the transaction is rolled back. */
    @Test
    void showsWhatTheNextReleaseWrites() {
        UUID shop = shops.registerOwner().shopId();
        UUID appointment = UUID.randomUUID();

        List<AuditEntryResponse> entries = TenantScope.inShop(
                shop,
                () -> new TransactionTemplate(transactions).execute(transaction -> {
                    transaction.setRollbackOnly();
                    jdbc.sql("ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_actor")
                            .update();
                    jdbc.sql("""
                            INSERT INTO audit_log (id, shop_id, occurred_at, actor_kind, action, subject_type, subject,
                                                   changes)
                            VALUES (gen_random_uuid(), ?, now(), 'CUSTOMER', 'UPDATED', 'APPOINTMENT', ?, '[]')""").params(shop, appointment).update();
                    var filter = new AuditFilter(appointment, null, null, null, null);
                    return log.list(shop, filter, Pageable.ofSize(20)).items();
                }));

        assertThat(entries).singleElement().satisfies(entry -> {
            assertThat(entry.actor()).isEqualTo(AuditActor.CUSTOMER);
            assertThat(entry.subject()).isEqualTo(AuditSubject.APPOINTMENT);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPDATE audit_log SET reason = 'x'", "DELETE FROM audit_log", "TRUNCATE audit_log"})
    void cannotBeChangedAfterwards(String statement) {
        shops.registerOwner();

        assertThatThrownBy(() -> jdbc.sql(statement).update()).hasMessageContaining("audit_log is append-only");
    }

    private List<JsonNode> entries(Session owner, String query) {
        JsonNode page =
                api.get("/audit-log?" + query).as(owner).send().expect(200).json();
        return StreamSupport.stream(page.get("items").spliterator(), false).toList();
    }

    private List<String> subjects(Session owner, String query) {
        return entries(owner, query).stream()
                .map(entry -> entry.get("subjectId").stringValue())
                .toList();
    }

    private long rowsOf(Session owner) {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE shop_id = ?")
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }
}
