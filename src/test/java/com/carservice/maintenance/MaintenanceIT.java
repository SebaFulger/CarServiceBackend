package com.carservice.maintenance;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** Work that comes back (ADR 0022). Days and kilometres are worked out by hand. */
@IntegrationTest
class MaintenanceIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private RowQueue queue;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private EntityManagerFactory database;

    private Session owner;
    private UUID car;
    private UUID oil;

    @BeforeEach
    void openAShopWhereOilIsChangedEveryTenThousandKilometres() {
        owner = shops.registerOwner();
        car = addCar(null);
        oil = addTemplate("Ulei și filtre", 10_000, 12);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void remindsAMonthAfterTheEndOfJanuaryOnTheLastDayOfFebruary() {
        UUID monthly = addTemplate("Verificare", 10_000, 1);

        ApiResponse job = saveJob("2026-01-31", 142_500, "DONE", monthly).expect(201);

        assertThat(job.json().get("jobTemplates").toString())
                .isEqualTo("[{\"id\":\"%s\",\"name\":\"Verificare\"}]".formatted(monthly));
        assertThat(api.get("/vehicles/" + car + "/maintenance")
                        .as(owner)
                        .send()
                        .expect(200)
                        .text())
                .isEqualTo("""
                        {"items":[{"jobTemplate":{"id":"%s","name":"Verificare"},"intervalKm":10000,"intervalMonths":1,\
                        "ownInterval":false,"lastDoneOn":"2026-01-31","lastDoneKm":142500,"lastServiceRecordId":"%s",\
                        "nextDueOn":"2026-02-28","nextDueKm":152500,"dueOn":"2026-02-28","estimated":false,\
                        "version":0}]}""".formatted(monthly, job.id()));
    }

    @Test
    void followsTheLatestFinishedJob() {
        UUID first = addJob("2026-03-01", 100_000, "DONE", oil);
        UUID second = addJob("2026-06-01", 110_000, "IN_PROGRESS", oil);
        assertDone("2026-03-01", first);

        changeJob(second, Map.of("status", "DONE"));
        assertDone("2026-06-01", second);
        changeJob(second, Map.of("status", "IN_PROGRESS"));
        assertDone("2026-03-01", first);
        changeJob(second, Map.of("status", "INVOICED"));
        assertDone("2026-06-01", second);

        changeJob(second, Map.of("serviceDate", "2026-07-15"));
        assertDone("2026-07-15", second);
        changeJob(second, Map.of("serviceDate", "2026-02-01", "mileageKm", 99_000));
        assertDone("2026-03-01", first);
        changeJob(second, Map.of("serviceDate", "2026-07-15", "mileageKm", 110_000));
        assertDone("2026-07-15", second);

        changeJob(second, Map.of("jobTemplateIds", List.of()));
        assertDone("2026-03-01", first);
        changeJob(second, Map.of("jobTemplateIds", List.of(oil)));
        assertDone("2026-07-15", second);

        deleteJob(second);
        assertDone("2026-03-01", first);
        deleteJob(first);
        assertThat(maintenance()).isEmpty();
    }

    @Test
    void changesNothingForAnOlderJob() {
        UUID latest = addJob("2026-06-01", 110_000, "DONE", oil);
        JsonNode before = maintenanceOf(oil);

        addJob("2026-04-01", 104_000, "DONE", oil);
        assertThat(maintenanceOf(oil)).isEqualTo(before);

        // 92 days are enough to say how the vehicle is driven, and that is all this one adds.
        addJob("2026-03-01", 100_000, "DONE", oil);
        assertDone("2026-06-01", latest);
        assertThat(maintenanceOf(oil).get("nextDueKm").intValue()).isEqualTo(120_000);
        assertThat(maintenanceOf(oil).get("dueOn").stringValue()).isEqualTo("2026-09-01");
    }

    @Test
    void waitsForTheNextJobWithAnotherIntervalOfTheTemplate() {
        UUID other = addCar(null);
        addJob("2026-01-10", 100_000, "DONE", oil);
        saveJob(other, "2026-01-10", 100_000, "DONE", List.of(oil)).expect(201);
        set(other, oil, Map.of("intervalMonths", 24, "version", 0)).expect(200);

        changeTemplate(oil, Map.of("intervalKm", 20_000, "intervalMonths", 6));

        assertThat(maintenanceOf(oil).get("nextDueOn").stringValue()).isEqualTo("2027-01-10");
        assertThat(maintenanceOf(oil).get("nextDueKm").intValue()).isEqualTo(110_000);

        addJob("2026-05-10", 103_000, "DONE", oil);
        assertThat(maintenanceOf(oil).get("nextDueOn").stringValue()).isEqualTo("2026-11-10");
        assertThat(maintenanceOf(oil).get("nextDueKm").intValue()).isEqualTo(123_000);

        saveJob(other, "2026-05-10", 103_000, "DONE", List.of(oil)).expect(201);
        JsonNode own = maintenance(other).getFirst();
        assertThat(own.get("nextDueOn").stringValue()).isEqualTo("2028-05-10");
        assertThat(own.has("nextDueKm")).isFalse();
        assertThat(own.get("ownInterval").booleanValue()).isTrue();
    }

    @Test
    void endsWithTheNextJobOnceTheTemplateHasNoInterval() {
        addJob("2026-01-10", 100_000, "DONE", oil);

        changeTemplate(oil, Map.of());
        assertDone("2026-01-10", null);

        addJob("2026-05-10", 103_000, "DONE", oil);
        assertThat(maintenance()).isEmpty();
    }

    /** 9,000 km in 181 days, so 10,000 km take 202. */
    @Test
    void estimatesWhenTheKilometresAreReached() {
        UUID everyTenThousand = addTemplate("Ulei", 10_000, null);
        addJob("2026-01-01", 100_000, "DONE");

        addJob("2026-07-01", 109_000, "DONE", everyTenThousand, oil);

        JsonNode byKilometres = maintenanceOf(everyTenThousand);
        assertThat(byKilometres.get("dueOn").stringValue()).isEqualTo("2027-01-19");
        assertThat(byKilometres.get("estimated").booleanValue()).isTrue();
        assertThat(byKilometres.has("nextDueOn")).isFalse();
        JsonNode both = maintenanceOf(oil);
        assertThat(both.get("dueOn").stringValue()).isEqualTo("2027-01-19");
        assertThat(both.get("nextDueOn").stringValue()).isEqualTo("2027-07-01");
    }

    /** Any later job tells how the vehicle was driven, also one that is not finished and has no type. */
    @Test
    void estimatesAnewWithEveryJob() {
        UUID everyTenThousand = addTemplate("Ulei", 10_000, null);
        addJob("2026-01-01", 100_000, "DONE", everyTenThousand);
        assertThat(maintenanceOf(everyTenThousand).has("dueOn")).isFalse();
        assertThat(maintenanceOf(everyTenThousand).get("estimated").booleanValue())
                .isFalse();

        UUID next = addJob("2026-07-01", 109_000, "DRAFT");
        assertThat(maintenanceOf(everyTenThousand).get("dueOn").stringValue()).isEqualTo("2026-07-22");

        deleteJob(next);
        assertThat(maintenanceOf(everyTenThousand).has("dueOn")).isFalse();
    }

    @Test
    void estimatesNothingFromEightyDaysOrFromBeforeANewOdometer() {
        UUID everyTenThousand = addTemplate("Ulei", 10_000, null);
        addJob("2026-01-01", 100_000, "DONE");
        addJob("2026-03-22", 104_000, "DONE", everyTenThousand);
        assertThat(maintenanceOf(everyTenThousand).has("dueOn")).isFalse();

        addJob("2026-05-01", 106_000, "DONE", everyTenThousand);
        assertThat(maintenanceOf(everyTenThousand).get("dueOn").stringValue())
                .as("6,000 km in 120 days")
                .isEqualTo("2026-11-17");

        api.post("/service-records")
                .as(owner)
                .json(with(job(car, "2026-06-01", 5, "DONE", List.of()), "mileageOverrideReason", "Bord înlocuit"))
                .send()
                .expect(201);
        assertThat(maintenanceOf(everyTenThousand).has("dueOn")).isFalse();
    }

    @Test
    void isDueTodayOnceSomebodyTypesThatItIsPastTheKilometres() {
        clock.moveTo(Instant.parse("2027-01-12T10:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        addJob("2026-12-01", 142_500, "DONE", oil);

        typeMileage(152_499);
        assertThat(maintenanceOf(oil).get("dueOn").stringValue()).isEqualTo("2027-12-01");
        typeMileage(152_500);
        assertThat(maintenanceOf(oil).get("dueOn").stringValue()).isEqualTo("2027-01-12");

        clock.moveTo(Instant.parse("2027-01-15T10:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        addJob("2026-11-20", 142_000, "DONE");
        assertThat(maintenanceOf(oil).get("dueOn").stringValue())
                .as("three days later, after something else")
                .isEqualTo("2027-01-12");

        // It was a slip.
        typeMileage(142_600);
        assertThat(maintenanceOf(oil).get("dueOn").stringValue()).isEqualTo("2027-12-01");
    }

    /** As an app of Phase 4 sends them. */
    @Test
    void keepsTypesAndIntervalIfTheyAreLeftOut() {
        UUID job = addJob("2026-01-31", 142_500, "DONE", oil);

        Map<String, Object> withoutTypes = job(car, "2026-02-01", 142_600, "DONE", List.of());
        withoutTypes.remove("jobTemplateIds");
        ApiResponse saved = api.put("/service-records/" + job)
                .as(owner)
                .json(with(withoutTypes, "version", 0))
                .send()
                .expect(200);
        ApiResponse template = api.put("/job-templates/" + oil)
                .as(owner)
                .json(Map.of("name", "Schimb ulei", "version", 0))
                .send()
                .expect(200);

        assertThat(saved.json().get("jobTemplates")).hasSize(1);
        assertDone("2026-02-01", job);
        assertThat(template.json().get("maintenance").toString())
                .isEqualTo("{\"intervalKm\":10000,\"intervalMonths\":12}");
        assertThat(changeTemplate(oil, Map.of()).json().get("maintenance").toString())
                .isEqualTo("{}");
    }

    @Test
    void savesAJobWithoutTypesThatDoNotExistAndDoesNotSayWhy() {
        Session stranger = shops.registerOwner();
        UUID theirs = shops.addTemplate(stranger);
        UUID deleted = addTemplate("Veche", null, 6);
        api.delete("/job-templates/" + deleted).as(owner).send().expect(204);

        List<String> answers = List.of(theirs, UUID.randomUUID(), deleted).stream()
                .map(type -> saveJob(addCar(null), "2026-01-31", 142_500, "DONE", List.of(oil, type))
                        .expect(201))
                .map(MaintenanceIT::withoutWhatAlwaysDiffers)
                .toList();

        assertThat(answers).containsOnly(answers.getFirst());
        assertThat(answers.getFirst()).contains("\"jobTemplates\":[{\"id\":\"*\",\"name\":\"Ulei și filtre\"}]");
        UUID job = addJob("2026-01-31", 142_500, "DONE", oil);
        assertThat(changeJob(job, Map.of("jobTemplateIds", List.of(theirs)))
                        .json()
                        .get("jobTemplates"))
                .isEmpty();
        assertThat(maintenance()).isEmpty();
    }

    @Test
    void takesTenTypesAndEachOnlyOnce() {
        List<UUID> ten = IntStream.range(0, 10)
                .mapToObj(n -> addTemplate("Tip " + n, null, 6))
                .toList();

        assertThat(saveJob(car, "2026-01-31", 1, "DONE", ten).expect(201).json().get("jobTemplates"))
                .hasSize(10);
        assertThat(saveJob(car, "2026-01-31", 1, "DONE", List.of(oil, oil))
                        .expect(201)
                        .json()
                        .get("jobTemplates"))
                .hasSize(1);
        saveJob(car, "2026-01-31", 1, "DONE", Collections.nCopies(11, oil))
                .expectError(400, "VALIDATION_FAILED", "jobTemplateIds TOO_LONG");
        saveJob(car, "2026-01-31", 1, "DONE", Collections.singletonList(null))
                .expectError(400, "VALIDATION_FAILED", "jobTemplateIds[0] REQUIRED");
    }

    @Test
    void hasOneRuleOfTheLaterDayAfterTwoJobsAtOnce() {
        for (int round = 0; round < 10; round++) {
            UUID raced = addCar(null);
            Race.between(
                            () -> saveJob(raced, "2026-03-01", 100_000, "DONE", List.of(oil)),
                            () -> saveJob(raced, "2026-06-01", 100_000, "DONE", List.of(oil)))
                    .forEach(answer -> answer.expect(201));

            assertThat(maintenance(raced))
                    .singleElement()
                    .satisfies(rule ->
                            assertThat(rule.get("lastDoneOn").stringValue()).isEqualTo("2026-06-01"));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void savesAJobWhileItsTemplateIsDeleted(boolean deletionFirst) {
        assertGoneAfter("job_templates", oil, deletionFirst, () -> saveJob("2026-03-01", 101_000, "DONE", oil));
    }

    /** The job gives every rule of the vehicle a new estimate, also the one that is just being deleted. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void savesAJobWhileTheTemplateOfAnotherRuleIsDeleted(boolean deletionFirst) {
        addJob("2026-01-01", 100_000, "DONE", oil);
        UUID rule = jdbc.sql("SELECT id FROM maintenance_rules WHERE vehicle_id = ?")
                .param(car)
                .query(UUID.class)
                .single();

        assertGoneAfter("maintenance_rules", rule, deletionFirst, () -> saveJob("2026-07-01", 109_000, "DONE"));
    }

    @Test
    void goesWithItsTemplateAndLeavesTheJobs() {
        UUID job = addJob("2026-01-31", 142_500, "DONE", oil);

        api.delete("/job-templates/" + oil).as(owner).send().expect(204);

        assertThat(maintenance()).isEmpty();
        assertThat(api.get("/service-records/" + job)
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("jobTemplates"))
                .isEmpty();
    }

    @Test
    void staysWithASoldVehicleAndGoesWithAnErasedCustomer() {
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        car = addCar(ana);
        addJob("2026-01-31", 142_500, "DONE", oil);
        set(car, addTemplate("Frâne", null, 24), Map.of("doneOn", "2026-02-01")).expect(200);

        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(dan, "TRANSFER", 1))
                .send()
                .expect(200);
        shops.eraseCustomer(owner, ana);
        assertThat(maintenance()).hasSize(2);

        shops.eraseCustomer(owner, dan);
        assertThat(rows("work_types")).isZero();
        assertThat(rows("maintenance_rules")).isZero();
    }

    @Test
    void isHiddenWithADeletedVehicle() {
        addJob("2026-01-31", 142_500, "DONE", oil);
        api.delete("/vehicles/" + car).as(owner).send().expect(204);

        api.get("/vehicles/" + car + "/maintenance").as(owner).send().expectError(404, "VEHICLE_NOT_FOUND");
        set(car, oil, Map.of("version", 0)).expectError(404, "VEHICLE_NOT_FOUND");
        stop(oil).expectError(404, "VEHICLE_NOT_FOUND");
    }

    @Test
    void countsWorkOfAnotherShopUntilThereIsAJobAfterIt() {
        JsonNode elsewhere = set(car, oil, Map.of("doneOn", "2026-05-01", "doneKm", 90_000))
                .expect(200)
                .json();
        assertThat(elsewhere.get("lastDoneOn").stringValue()).isEqualTo("2026-05-01");
        assertThat(elsewhere.get("nextDueKm").intValue()).isEqualTo(100_000);
        assertThat(elsewhere.get("nextDueOn").stringValue()).isEqualTo("2027-05-01");
        assertThat(elsewhere.get("ownInterval").booleanValue()).isFalse();
        assertThat(elsewhere.has("lastServiceRecordId")).isFalse();

        addJob("2026-04-01", 89_000, "DONE", oil);
        assertDone("2026-05-01", null);

        UUID sameDay = addJob("2026-05-01", 90_000, "DONE", oil);
        assertDone("2026-05-01", sameDay);
        UUID later = addJob("2026-06-01", 91_000, "DONE", oil);
        assertDone("2026-06-01", later);
    }

    @Test
    void takesAnIntervalOfItsOwnAndGivesItBack() {
        addJob("2026-01-31", 142_500, "DONE", oil);

        JsonNode own = set(car, oil, Map.of("intervalKm", 120_000, "version", 0))
                .expect(200)
                .json();
        assertThat(own.get("ownInterval").booleanValue()).isTrue();
        assertThat(own.get("nextDueKm").intValue()).isEqualTo(262_500);
        assertThat(own.has("intervalMonths")).isFalse();
        assertThat(own).isEqualTo(maintenanceOf(oil));

        JsonNode followed = set(car, oil, Map.of("version", own.get("version").intValue()))
                .expect(200)
                .json();
        assertThat(followed.get("ownInterval").booleanValue()).isFalse();
        assertThat(followed.get("nextDueKm").intValue()).isEqualTo(152_500);
        assertThat(followed.get("nextDueOn").stringValue()).isEqualTo("2027-01-31");
    }

    /** A job that is opened for a correction, or deleted. */
    @ParameterizedTest
    @ValueSource(strings = {"opened", "deleted"})
    void keepsItsOwnIntervalForTheNextJob(String what) {
        UUID job = addJob("2026-01-31", 142_500, "DONE", oil);
        addJob("2026-01-31", 142_500, "DONE", addTemplate("Zgomot", 60_000, null));
        set(car, oil, Map.of("intervalKm", 120_000, "version", 0)).expect(200);

        if (what.equals("opened")) {
            changeJob(job, Map.of("status", "IN_PROGRESS"));
        } else {
            deleteJob(job);
        }

        // Nothing is due, and it stands behind the one that only has no day.
        assertThat(maintenance()).extracting(MaintenanceIT::nameOf).containsExactly("Zgomot", "Ulei și filtre");
        JsonNode waiting = maintenanceOf(oil);
        assertThat(waiting.propertyNames())
                .containsExactlyInAnyOrder("jobTemplate", "intervalKm", "ownInterval", "estimated", "version");
        assertThat(api.get("/vehicles/" + car + "/outlook")
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("items"))
                .isEmpty();

        // It can get another interval, and follows its template again only with a day to count from.
        int version = waiting.get("version").intValue();
        JsonNode changed = set(car, oil, Map.of("intervalKm", 100_000, "version", version))
                .expect(200)
                .json();
        assertThat(changed.get("intervalKm").intValue()).isEqualTo(100_000);
        assertThat(changed.has("lastDoneOn")).isFalse();
        int next = changed.get("version").intValue();
        set(car, oil, Map.of("version", next)).expectError(400, "VALIDATION_FAILED", "doneOn REQUIRED");

        addJob("2026-04-01", 150_000, "DONE", oil);
        assertThat(maintenanceOf(oil).get("nextDueKm").intValue()).isEqualTo(250_000);
        assertThat(maintenanceOf(oil).get("ownInterval").booleanValue()).isTrue();
    }

    /** It was never more than a copy of the template. */
    @Test
    void endsWithItsLastJobIfItFollowsTheTemplate() {
        UUID job = addJob("2026-01-31", 142_500, "DONE", oil);

        changeJob(job, Map.of("status", "IN_PROGRESS"));

        assertThat(maintenance()).isEmpty();
    }

    @Test
    void saysWhatIsMissingOrImpossible() {
        UUID neverAgain = addTemplate("Baterie", null, null);

        set(car, oil, Map.of()).expectError(400, "VALIDATION_FAILED", "doneOn REQUIRED");
        set(car, oil, Map.of("doneKm", 5)).expectError(400, "VALIDATION_FAILED", "doneOn REQUIRED");
        set(car, neverAgain, Map.of("doneOn", "2026-01-31"))
                .expectError(400, "VALIDATION_FAILED", "intervalKm REQUIRED");
        set(car, oil, Map.of("doneOn", "1949-12-31")).expectError(400, "VALIDATION_FAILED", "doneOn OUT_OF_RANGE");
        set(car, oil, Map.of("doneOn", "2099-01-01")).expectError(400, "VALIDATION_FAILED", "doneOn IN_FUTURE");
        set(car, oil, Map.of("intervalKm", 499, "intervalMonths", 241, "doneKm", -1))
                .expectError(
                        400,
                        "VALIDATION_FAILED",
                        "doneKm OUT_OF_RANGE",
                        "intervalKm OUT_OF_RANGE",
                        "intervalMonths OUT_OF_RANGE");
        api.post("/job-templates")
                .as(owner)
                .json(Map.of("name", "Prea des", "maintenance", Map.of("intervalKm", 499)))
                .send()
                .expectError(400, "VALIDATION_FAILED", "maintenance.intervalKm OUT_OF_RANGE");
        assertThat(rows("maintenance_rules")).isZero();
    }

    /** The day in the shop counts: at 23:30 in London it is already tomorrow in Bucharest. */
    @Test
    void takesWorkOfAnotherShopUpToTodayInTheShop() {
        clock.moveTo(Instant.parse("2027-01-12T22:30:00Z"));
        owner = shops.signIn(owner.email(), owner.password());

        set(car, oil, Map.of("doneOn", "2027-01-14")).expectError(400, "VALIDATION_FAILED", "doneOn IN_FUTURE");
        set(car, oil, Map.of("doneOn", "2027-01-13")).expect(200);
    }

    @Test
    void refusesAChangeOfWhatSomebodyElseHasChanged() {
        Map<String, Object> done = Map.of("doneOn", "2026-01-31");
        List<ApiResponse> both =
                queue.at("vehicles", car, List.of(() -> set(car, oil, done), () -> set(car, oil, done)));
        both.getFirst().expect(200);
        both.getLast().expectError(409, "STALE_VERSION");
        int version = maintenanceOf(oil).get("version").intValue();

        set(car, oil, with(done, "version", version + 1)).expectError(409, "STALE_VERSION");
        set(car, oil, with(with(done, "intervalKm", 5_000), "version", version)).expect(200);
        set(car, oil, with(done, "version", version)).expectError(409, "STALE_VERSION");

        stop(oil).expect(204);
        set(car, oil, with(done, "version", version + 1)).expectError(409, "STALE_VERSION");
    }

    @Test
    void staysStoppedUntilTheNextJobOfItsType() {
        UUID job = addJob("2026-01-31", 142_500, "DONE", oil);
        stop(oil).expect(204);
        stop(oil).expectError(404, "MAINTENANCE_NOT_FOUND");

        changeJob(job, Map.of("description", "Schimb ulei, bușon nou", "serviceDate", "2026-02-01"));
        addJob("2026-01-10", 142_000, "DONE", oil);
        addJob("2026-03-01", 143_000, "DONE", addTemplate("Frâne", null, 24));
        typeMileage(160_000);
        assertThat(maintenance()).extracting(MaintenanceIT::nameOf).containsExactly("Frâne");

        addJob("2026-04-01", 160_100, "DONE", oil);
        assertThat(maintenanceOf(oil).get("lastDoneOn").stringValue()).isEqualTo("2026-04-01");
    }

    @Test
    void listsTheFirstDueFirstAndThoseWithoutADayLast() {
        addJob(
                "2026-01-31",
                142_500,
                "DONE",
                addTemplate("Distribuție", 60_000, null),
                addTemplate("Aer condiționat", null, 24),
                addTemplate("Anvelope", null, 6),
                addTemplate("Alt ulei", 10_000, 12),
                oil);

        assertThat(maintenance())
                .extracting(MaintenanceIT::nameOf)
                .containsExactly("Anvelope", "Alt ulei", "Ulei și filtre", "Aer condiționat", "Distribuție");
    }

    @Test
    void readsManyRulesWithAsManyStatementsAsOne() {
        UUID other = addCar(null);
        saveJob(other, "2026-01-31", 142_500, "DONE", List.of(oil)).expect(201);
        for (int n = 0; n < 6; n++) {
            addJob("2026-01-31", 142_500, "DONE", addTemplate("Tip " + n, 10_000, 6), oil);
        }

        assertThat(maintenance()).hasSize(7);
        assertThat(statementsOf(() -> maintenance())).isEqualTo(statementsOf(() -> maintenance(other)));
        assertThat(statementsOf(() -> addJob("2026-02-01", 142_600, "DRAFT")))
                .isEqualTo(statementsOf(() -> saveJob(other, "2026-02-01", 142_600, "DRAFT", List.of())
                        .expect(201)));
    }

    /** Nobody has that many. The type of the job at hand is among them, whatever the others are. */
    @Test
    void reads200RulesAtMost() {
        jdbc.sql("""
                        WITH types AS (
                            INSERT INTO job_templates (id, shop_id, name, interval_months, version, created_at, updated_at)
                            SELECT gen_random_uuid(), ?, 'Tip ' || n, 12, 0, now(), now() FROM generate_series(1, 230) AS n
                            RETURNING id, shop_id),
                        done AS (
                            INSERT INTO work_types (id, shop_id, vehicle_id, job_template_id, done_on)
                            SELECT gen_random_uuid(), shop_id, ?, id, DATE '2026-01-31' FROM types)
                        INSERT INTO maintenance_rules (id, shop_id, vehicle_id, job_template_id, interval_months,
                                                       own_interval, last_done_on, version, created_at, updated_at)
                        SELECT id, shop_id, ?, id, 12, false, DATE '2026-01-31', 0, now(), now() FROM types""").params(owner.shopId(), car, car).update();
        UUID lastOfAll = jdbc.sql("SELECT id FROM job_templates WHERE shop_id = ? AND id <> ? ORDER BY id DESC LIMIT 1")
                .params(owner.shopId(), oil)
                .query(UUID.class)
                .single();

        addJob("2025-01-31", 142_500, "DONE", oil);
        addJob("2026-03-31", 142_500, "DONE", lastOfAll);

        assertThat(maintenance())
                .hasSize(200)
                .first()
                .satisfies(rule -> assertThat(nameOf(rule)).isEqualTo("Ulei și filtre"));
        assertThat(jdbc.sql("SELECT last_done_on::text FROM maintenance_rules WHERE job_template_id = ?")
                        .param(lastOfAll)
                        .query(String.class)
                        .single())
                .isEqualTo("2026-03-31");
    }

    /** With the type each time, or nobody could tell which of them has changed. */
    @Test
    void logsWhoChangedWhat() {
        int version = set(car, oil, Map.of("doneOn", "2026-01-31", "doneKm", 142_500))
                .expect(200)
                .json()
                .get("version")
                .intValue();
        int next = set(
                        car,
                        oil,
                        Map.of("intervalKm", 15_000, "doneOn", "2026-01-31", "doneKm", 142_500, "version", version))
                .expect(200)
                .json()
                .get("version")
                .intValue();
        set(car, oil, Map.of("intervalKm", 15_000, "doneOn", "2026-01-31", "doneKm", 142_500, "version", next))
                .expect(200);
        stop(oil).expect(204);
        UUID job = addJob("2026-01-31", 142_500, "DONE", oil);
        changeTemplate(oil, Map.of("intervalMonths", 6));

        String type = "{\"field\":\"jobTemplateId\",\"after\":\"%s\"}".formatted(oil);
        assertThat(changesOf(car, "UPDATED"))
                .containsExactly("""
                        [{"field":"jobTemplateId","before":"%s"},{"field":"intervalKm","before":"15000"}]""".formatted(oil), """
                        [%s,{"field":"intervalKm","before":"10000","after":"15000"},\
                        {"field":"intervalMonths","before":"12"}]""".formatted(type), """
                        [%s,{"field":"intervalKm","after":"10000"},{"field":"intervalMonths","after":"12"},\
                        {"field":"doneOn","after":"2026-01-31"},{"field":"doneKm","after":"142500"}]""".formatted(type));
        assertThat(changesOf(job, "CREATED").getFirst()).contains("{\"field\":\"jobTemplateIds\",\"after\":\"1\"}");
        assertThat(changesOf(oil, "UPDATED")).containsExactly("""
                        [{"field":"intervalKm","before":"10000"},\
                        {"field":"intervalMonths","before":"12","after":"6"}]""");
    }

    /** A phone that has the copy gets it again. */
    @Test
    void isPartOfTheOfflineCopyAsFarAsJobsAndTemplatesShowIt() {
        UUID job = addJob("2026-01-31", 142_500, "IN_PROGRESS");
        String known = api.get("/offline-copy").as(owner).send().expect(200).header("ETag");

        changeJob(job, Map.of("jobTemplateIds", List.of(oil)));

        ApiResponse copy = api.get("/offline-copy")
                .as(owner)
                .header("If-None-Match", known)
                .send()
                .expect(200);
        assertThat(copy.json().get("serviceRecords").get(0).get("jobTemplates").toString())
                .isEqualTo("[{\"id\":\"%s\",\"name\":\"Ulei și filtre\"}]".formatted(oil));
        assertThat(copy.json().get("jobTemplates").get(0).get("maintenance").toString())
                .isEqualTo("{\"intervalKm\":10000,\"intervalMonths\":12}");

        changeTemplate(oil, Map.of("intervalKm", 15_000));
        api.get("/offline-copy")
                .as(owner)
                .header("If-None-Match", copy.header("ETag"))
                .send()
                .expect(200);
    }

    private UUID addCar(UUID customer) {
        return api.post("/vehicles")
                .as(owner)
                .json(with(with(newVehicle(), "mileageKm", null), "customerId", customer))
                .send()
                .expect(201)
                .id();
    }

    private UUID addTemplate(String name, Integer intervalKm, Integer intervalMonths) {
        Map<String, Object> interval = new HashMap<>();
        interval.put("intervalKm", intervalKm);
        interval.put("intervalMonths", intervalMonths);
        return api.post("/job-templates")
                .as(owner)
                .json(Map.of("name", name, "maintenance", interval))
                .send()
                .expect(201)
                .id();
    }

    private ApiResponse changeTemplate(UUID template, Map<String, Object> interval) {
        JsonNode known = api.get("/job-templates/" + template)
                .as(owner)
                .send()
                .expect(200)
                .json();
        return api.put("/job-templates/" + template)
                .as(owner)
                .json(Map.of(
                        "name", known.get("name").stringValue(),
                        "version", known.get("version").intValue(),
                        "maintenance", interval))
                .send()
                .expect(200);
    }

    private UUID addJob(String day, int mileageKm, String status, UUID... types) {
        return saveJob(day, mileageKm, status, types).expect(201).id();
    }

    private ApiResponse saveJob(String day, int mileageKm, String status, UUID... types) {
        return saveJob(car, day, mileageKm, status, List.of(types));
    }

    private ApiResponse saveJob(UUID vehicle, String day, int mileageKm, String status, List<UUID> types) {
        return api.post("/service-records")
                .as(owner)
                .json(job(vehicle, day, mileageKm, status, types))
                .send();
    }

    private Map<String, Object> job(UUID vehicle, String day, int mileageKm, String status, List<UUID> types) {
        Map<String, Object> job = newWork(vehicle, owner.userId());
        job.putAll(Map.of("serviceDate", day, "mileageKm", mileageKm, "status", status, "jobTemplateIds", types));
        return job;
    }

    /** The rest stays as it is. */
    private ApiResponse changeJob(UUID id, Map<String, Object> fields) {
        JsonNode known =
                api.get("/service-records/" + id).as(owner).send().expect(200).json();
        Map<String, Object> change = job(
                car,
                known.get("serviceDate").stringValue(),
                known.get("mileageKm").intValue(),
                known.get("status").stringValue(),
                List.of());
        change.remove("jobTemplateIds");
        change.put("version", known.get("version").intValue());
        change.put("mileageOverrideReason", "Corectat");
        change.putAll(fields);
        return api.put("/service-records/" + id).as(owner).json(change).send().expect(200);
    }

    private void deleteJob(UUID id) {
        api.delete("/service-records/" + id).as(owner).send().expect(204);
    }

    private void typeMileage(int mileageKm) {
        JsonNode known =
                api.get("/vehicles/" + car).as(owner).send().expect(200).json();
        Map<String, Object> change = with(newVehicle(), "mileageKm", mileageKm);
        change.put("version", known.get("version").intValue());
        change.put("mileageOverrideReason", "Citit greșit");
        api.put("/vehicles/" + car).as(owner).json(change).send().expect(200);
    }

    private ApiResponse set(UUID vehicle, UUID template, Map<String, Object> maintenance) {
        return api.put("/vehicles/" + vehicle + "/maintenance/" + template)
                .as(owner)
                .json(maintenance)
                .send();
    }

    private ApiResponse stop(UUID template) {
        return api.delete("/vehicles/" + car + "/maintenance/" + template)
                .as(owner)
                .send();
    }

    private List<JsonNode> maintenance() {
        return maintenance(car);
    }

    private List<JsonNode> maintenance(UUID vehicle) {
        JsonNode plan = api.get("/vehicles/" + vehicle + "/maintenance")
                .as(owner)
                .send()
                .expect(200)
                .json();
        return StreamSupport.stream(plan.get("items").spliterator(), false).toList();
    }

    private JsonNode maintenanceOf(UUID template) {
        return maintenance().stream()
                .filter(rule -> rule.get("jobTemplate").get("id").stringValue().equals(template.toString()))
                .findFirst()
                .orElseThrow();
    }

    /** @param job null for any other than a job of this vehicle, or for one that does not matter */
    private void assertDone(String day, UUID job) {
        assertThat(maintenance()).singleElement().satisfies(rule -> {
            assertThat(rule.get("lastDoneOn").stringValue()).isEqualTo(day);
            if (job != null) {
                assertThat(rule.get("lastServiceRecordId").stringValue()).isEqualTo(job.toString());
            }
        });
    }

    private void assertGoneAfter(String table, UUID row, boolean deletionFirst, Supplier<ApiResponse> save) {
        Supplier<ApiResponse> delete =
                () -> api.delete("/job-templates/" + oil).as(owner).send();

        List<ApiResponse> answers = queue.at(table, row, deletionFirst ? List.of(delete, save) : List.of(save, delete));

        (deletionFirst ? answers.getLast() : answers.getFirst()).expect(201);
        (deletionFirst ? answers.getFirst() : answers.getLast()).expect(204);
        assertThat(rows("maintenance_rules")).isZero();
    }

    private List<String> changesOf(UUID subject, String action) {
        JsonNode page = api.get("/audit-log?subjectId=" + subject + "&action=" + action)
                .as(owner)
                .send()
                .expect(200)
                .json();
        return StreamSupport.stream(page.get("items").spliterator(), false)
                .map(entry -> entry.get("changes").toString())
                .toList();
    }

    private long rows(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE shop_id = ?")
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }

    private long statementsOf(Runnable request) {
        Statistics statistics = database.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            request.run();
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private static String nameOf(JsonNode rule) {
        return rule.get("jobTemplate").get("name").stringValue();
    }

    private static String withoutWhatAlwaysDiffers(ApiResponse job) {
        return job.text()
                .replaceAll("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", "*")
                .replaceAll("CJ\\d+TST", "*")
                .replaceAll("\"(created|updated)At\":\"[^\"]+\"", "*");
    }
}
