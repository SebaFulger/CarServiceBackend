package com.carservice;

import static com.carservice.support.Bodies.newEmail;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.carservice.message.Messenger;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiDescription;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.LeakedPasswordService;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestAdmins;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * Every field of every request body, held against the rules openapi.yaml gives it. The cases are made from that file,
 * so a new field or endpoint is tested without anyone thinking of it.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ValidationIT {

    private static final Object LEFT_OUT = new Object();
    private static final Pattern FACT =
            Pattern.compile("(\\S+ \\S+), body application/json \\.(\\w+(?:(?: \\[])? \\.\\w+)?): (\\w+)");
    private static final Pattern IN_A_LIST = Pattern.compile("(\\w+)\\[0]\\.(\\w+)");
    private static final Pattern IN_AN_OBJECT = Pattern.compile("(\\w+)\\.(\\w+)");

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestAdmins admins;

    @Autowired
    private Messenger messenger;

    @Autowired
    private ShopRows rows;

    @Autowired
    private TestClock clock;

    private Session owner;
    private Map<String, Request> requests;
    private List<String> before;

    /** A valid request. The tests change one thing about it. */
    private record Request(String path, Map<String, Object> body, int status) {}

    /**
     * One property of a request body, with its keywords from the contract.
     *
     * @param name for a list of objects, one of a property in the first of them, such as lines[0].quantity. For an
     *     object, one of a property in it, such as maintenance.intervalKm
     */
    private record Field(String endpoint, String name, Map<String, String> rules) {

        boolean isRequired() {
            return rules.containsKey("required");
        }

        boolean is(String keyword, String value) {
            return value.equals(rules.get(keyword));
        }

        /** Text without a form of its own. */
        boolean isPlainText() {
            return is("type", "string")
                    && Stream.of("format", "pattern", "enum").noneMatch(rules::containsKey);
        }
    }

    @BeforeAll
    void openAShop() {
        owner = shops.registerOwner();
        requests = requestsOf(owner, newEmail());
        before = rows.of(owner.shopId());
    }

    @AfterAll
    void hasChangedNothing() {
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @ParameterizedTest
    @MethodSource("wrongValues")
    void namesTheFieldThatIsWrong(String endpoint, String field, Object value, String code) {
        Request valid = requestFor(endpoint);
        Map<String, Object> body = with(valid.body(), field, value);

        ApiResponse answer = call(owner, endpoint, valid).json(body).send();

        if (code.equals("MALFORMED_REQUEST")) {
            answer.expectError(400, code);
        } else {
            answer.expectError(400, "VALIDATION_FAILED", field + " " + code);
        }
    }

    private static Map<String, Object> with(Map<String, Object> body, String field, Object value) {
        Matcher inAList = IN_A_LIST.matcher(field);
        if (inAList.matches()) {
            List<Object> changed = new ArrayList<>((List<?>) body.get(inAList.group(1)));
            changed.set(0, with(objectAt(changed.getFirst()), inAList.group(2), value));
            return Bodies.with(body, inAList.group(1), changed);
        }
        Matcher inAnObject = IN_AN_OBJECT.matcher(field);
        if (inAnObject.matches()) {
            String object = inAnObject.group(1);
            return Bodies.with(body, object, with(objectAt(body.get(object)), inAnObject.group(2), value));
        }
        Map<String, Object> changed = Bodies.with(body, field, value);
        if (value == LEFT_OUT) {
            changed.remove(field);
        }
        return changed;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> objectAt(Object item) {
        return (Map<String, Object>) item;
    }

    private static Stream<Arguments> wrongValues() {
        return fields().stream()
                .flatMap(field -> wrongValuesOf(field).entrySet().stream()
                        .map(wrong -> argumentSet(
                                "%s: %s = %s".formatted(field.endpoint(), field.name(), shown(wrong.getKey())),
                                field.endpoint(),
                                field.name(),
                                wrong.getKey(),
                                wrong.getValue())));
    }

    private static Map<Object, String> wrongValuesOf(Field field) {
        Map<Object, String> wrong = new LinkedHashMap<>();
        if (field.isRequired()) {
            wrong.put(LEFT_OUT, "REQUIRED");
            wrong.put(null, "REQUIRED");
        }
        switch (field.rules().get("type")) {
            case "string" -> {
                if (field.isRequired()) {
                    wrong.put(" \t", "REQUIRED");
                    if (!field.name().toLowerCase().contains("password")
                            && !field.rules().containsKey("enum")) {
                        // Nothing that anyone could see. Passwords are taken as typed, and names of values are not
                        // text.
                        wrong.put("\u200b", "REQUIRED");
                    }
                }
                Stream.of(5, true, List.of("x"), Map.of("x", 1)).forEach(value -> wrong.put(value, "INVALID_FORMAT"));
            }
            case "integer" -> {
                Stream.of("5", 5.5, true, List.of(5)).forEach(value -> wrong.put(value, "INVALID_FORMAT"));
                wrong.put(2_147_483_648L, "MALFORMED_REQUEST");
            }
            case "number" -> Stream.of("5.50", true, List.of(5)).forEach(value -> wrong.put(value, "INVALID_FORMAT"));
            case "boolean" -> Stream.of("true", 1).forEach(value -> wrong.put(value, "INVALID_FORMAT"));
            case "array" -> Stream.of("x", 5, Map.of("x", 1)).forEach(value -> wrong.put(value, "INVALID_FORMAT"));
            case "object" -> Stream.of("x", 5, List.of("x")).forEach(value -> wrong.put(value, "INVALID_FORMAT"));
            default -> throw new IllegalStateException("No wrong values for " + field);
        }
        if (field.isPlainText()) {
            wrong.put("a\0b", "MALFORMED_REQUEST");
        }
        wrong.putAll(wrongByTheTextOfTheContract(field));
        field.rules().forEach((rule, limit) -> {
            switch (rule) {
                case "maxLength" -> wrong.put("x".repeat(Integer.parseInt(limit) + 1), "TOO_LONG");
                case "minLength" -> {
                    if (!limit.equals("1")) {
                        wrong.put("x".repeat(Integer.parseInt(limit) - 1), "TOO_SHORT");
                    }
                }
                case "minimum" -> wrong.put(new BigDecimal(limit).subtract(BigDecimal.ONE), "OUT_OF_RANGE");
                case "maximum" -> wrong.put(new BigDecimal(limit).add(BigDecimal.ONE), "OUT_OF_RANGE");
                case "enum" -> Stream.of("NOBODY", "owner").forEach(value -> wrong.put(value, "INVALID_VALUE"));
                case "pattern" -> malformedText(field.name()).forEach(value -> wrong.put(value, "INVALID_FORMAT"));
                case "format" -> malformed(limit).forEach(value -> wrong.put(value, "INVALID_FORMAT"));
                default -> {}
            }
        });
        return wrong;
    }

    /** Rules the contract can only describe. By name, so that they hold for every request that has the field. */
    private static Map<Object, String> wrongByTheTextOfTheContract(Field field) {
        return switch (field.name().replaceAll(".*\\.", "")) {
            // Short enough as sent, but not a plate or a VIN once the spaces and hyphens are gone.
            case "licensePlate" -> Map.of("-", "INVALID_FORMAT", "CJ 12 345 678 901", "INVALID_FORMAT");
            case "vin" ->
                Map.of(
                        "UU1KSD0A65800000", "INVALID_FORMAT",
                        "UU1KSD0A6580000012", "INVALID_FORMAT",
                        "OU1KSD0A658000001", "INVALID_FORMAT");
            case "labourRate", "unitPrice" -> Map.of(new BigDecimal("5.005"), "TOO_MANY_DECIMALS");
            case "quantity" -> Map.of(new BigDecimal("5.0005"), "TOO_MANY_DECIMALS");
            case "year" -> Map.of(3000, "OUT_OF_RANGE");
            case "serviceDate" -> Map.of("9999-12-31", "IN_FUTURE");
            // An appointment is from today to two years ahead.
            case "day" -> Map.of("2001-01-01", "OUT_OF_RANGE", "9999-12-31", "OUT_OF_RANGE");
            case "toDay" -> Map.of("2001-01-01", "OUT_OF_RANGE", "9999-12-31", "OUT_OF_RANGE");
            case "endTime" -> Map.of("10:00", "OUT_OF_RANGE");
            case "closes" -> Map.of("09:00", "OUT_OF_RANGE");
            case "doneOn" -> Map.of("1949-12-31", "OUT_OF_RANGE", "9999-12-31", "IN_FUTURE");
            case "inspectionExpiresOn", "insuranceExpiresOn", "roadTaxExpiresOn" ->
                Map.of("1949-12-31", "OUT_OF_RANGE", "2101-01-01", "OUT_OF_RANGE");
            case "password", "newPassword" ->
                field.is("minLength", "12")
                        ? Map.of("ș".repeat(36) + "a", "TOO_LONG", LeakedPasswordService.LEAKED, "BREACHED_PASSWORD")
                        : Map.of();
            default -> Map.of();
        };
    }

    private static List<String> malformedText(String name) {
        if (name.toLowerCase().contains("email")) {
            return List.of(
                    "ana",
                    "ana@",
                    "ana@localhost",
                    "fără@exemplu.ro",
                    "ana@mașină.ro",
                    "ana pop@shop.test",
                    "ana@shop.test, dan@shop.test");
        }
        if (Set.of("startTime", "endTime").contains(name) || name.startsWith("openingHours")) {
            return List.of("8:00", "24:00", "10:60", "10:00:00", "zece");
        }
        return name.equals("token")
                ? List.of("telefon-ș", "two words", "漢".repeat(1024))
                : List.of("sună-mă", "1234", "0".repeat(31));
    }

    private static List<String> malformed(String format) {
        return switch (format) {
            // Java reads the second one as an id.
            case "uuid" -> List.of("nord", "1-2-3-4-5");
            case "date" -> List.of("2026-02-29", "31.12.2025", "2026-1-5", "2026-01-05T00:00:00Z");
            default -> List.of();
        };
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsNothingButAJsonObject(String endpoint) {
        Request valid = requestFor(endpoint);
        for (String body : List.of("", "[]", "{")) {
            call(owner, endpoint, valid).body("application/json", body).send().expectError(400, "MALFORMED_REQUEST");
        }
        call(owner, endpoint, valid).body("text/plain", "{}").send().expectError(415, "UNSUPPORTED_MEDIA_TYPE");
    }

    private static Stream<String> endpoints() {
        return fields().stream().map(Field::endpoint).distinct();
    }

    /** Unknown properties are ignored, so nobody can send along what the server decides. */
    @Test
    void ignoresWhatTheContractDoesNotOffer() {
        Session caller = shops.registerOwner();
        Map<String, Object> extras = new HashMap<>(Map.of(
                "id", "0193f0a1-dead-7000-8000-000000000001",
                "shopId", owner.shopId(),
                "role", "READ_ONLY",
                "active", false,
                "status", "SUSPENDED",
                "currency", "XTS",
                "timeZone", "Pacific/Chatham",
                "createdAt", "2001-01-01T00:00:00Z",
                "deletedAt", "2001-01-01T00:00:00Z",
                "version", 41));
        extras.put("email", "someone-else@shop.test");
        String newcomer = newEmail();

        Map<String, Request> offered = requestsOf(caller, newcomer);
        // It suspends the shop, which is what the others must not do.
        offered.remove("POST /shop/closure");

        offered.forEach((endpoint, request) -> {
            Map<String, Object> body = new HashMap<>(extras);
            body.putAll(request.body());
            ApiResponse answer = call(caller, endpoint, request).json(body).send();
            assertThat(answer.status()).as(endpoint + answer.text()).isEqualTo(request.status());
        });

        List<String> stored = new ArrayList<>(rows.of(caller.shopId()));
        stored.addAll(rows.of(shops.signIn(newcomer, TestShops.PASSWORD).shopId()));
        // The rows also hold random ids and hashes, so a text as short as "dead" would turn up by chance.
        assertThat(stored)
                .hasSizeGreaterThan(10)
                .allSatisfy(row -> assertThat(row)
                        .doesNotContain(
                                "0193f0a1-dead",
                                owner.shopId().toString(),
                                "READ_ONLY",
                                "\"active\": false",
                                "SUSPENDED")
                        .doesNotContain("\"XTS\"", "Chatham", "2001-01-01", "\"version\": 41", "someone-else"));
    }

    /** An address longer than any is refused by its length. Its form is not even looked at, which could take the API down. */
    @Test
    void refusesAnAddressOfThousandsOfParts() {
        api.post("/auth/register")
                .json(Bodies.registration("ana@" + "a.".repeat(20_000) + "!"))
                .send()
                .expectError(400, "VALIDATION_FAILED", "email TOO_LONG");
    }

    /** What is at the limit is inside it, and a letter counts once however many bytes it needs. */
    @ParameterizedTest
    @ValueSource(strings = {"maximum", "minimum"})
    void acceptsEveryFieldAtItsLimit(String limit) {
        Session caller = shops.registerOwner();
        requestsOf(caller, newEmail()).forEach((endpoint, request) -> {
            Map<String, Object> atTheLimit = new HashMap<>();
            for (Field field : fields()) {
                if (!field.endpoint().equals(endpoint)) {
                    continue;
                }
                // Together they would be over the limit of the total. ServiceRecordIT has each of them.
                if (limit.equals("maximum") && endpoint.contains("/service-records") && field.is("type", "number")) {
                    continue;
                }
                if (field.rules().containsKey(limit)) {
                    atTheLimit.put(field.name(), new BigDecimal(field.rules().get(limit)));
                } else if (limit.equals("maximum") && field.isPlainText() && !isSecretOrIdentifier(field)) {
                    int length = Integer.parseInt(field.rules().get("maxLength"));
                    // Another letter in a change, because the names of templates are unique.
                    atTheLimit.put(field.name(), (endpoint.startsWith("PUT") ? "ț" : "ș").repeat(length));
                }
            }
            Map<String, Object> body = request.body();
            for (var each : atTheLimit.entrySet()) {
                body = with(body, each.getKey(), each.getValue());
            }

            ApiResponse answer = call(caller, endpoint, request).json(body).send();

            assertThat(answer.status()).as(endpoint + answer.text()).isEqualTo(request.status());
            atTheLimit.forEach((name, value) -> {
                JsonNode shown = answer.text().isEmpty() ? null : valueAt(answer.json(), name);
                if (shown != null && shown.isNumber()) {
                    assertThat(shown.decimalValue()).isEqualByComparingTo((BigDecimal) value);
                } else if (shown != null) {
                    assertThat(shown.stringValue()).isEqualTo(value);
                }
            });
        });
    }

    private static JsonNode valueAt(JsonNode answer, String field) {
        Matcher inAList = IN_A_LIST.matcher(field);
        if (inAList.matches()) {
            return answer.get(inAList.group(1)).get(0).get(inAList.group(2));
        }
        Matcher inAnObject = IN_AN_OBJECT.matcher(field);
        return inAnObject.matches() ? answer.get(inAnObject.group(1)).get(inAnObject.group(2)) : answer.get(field);
    }

    /** These have their own rules, which other tests are about. */
    private static boolean isSecretOrIdentifier(Field field) {
        return Set.of(
                        "licensePlate",
                        "vin",
                        "email",
                        "newEmail",
                        "password",
                        "currentPassword",
                        "newPassword",
                        "token",
                        "refreshToken")
                .contains(field.name());
    }

    @Test
    void measuresTheLengthOfAPasswordInLettersAndItsLimitInBytes() {
        String longest = "ș".repeat(35) + "ab";
        String email = register(longest);
        register("ș".repeat(12));

        signIn(email, longest).expect(200);
        signIn(email, longest.substring(0, 36)).expectError(401, "INVALID_CREDENTIALS");
        for (var wrong : Map.of("ș".repeat(11), "TOO_SHORT", "ș".repeat(36) + "a", "TOO_LONG")
                .entrySet()) {
            api.post("/auth/register/confirm")
                    .json(Bodies.with(Bodies.newShop("unknown"), "password", wrong.getKey()))
                    .send()
                    .expectError(400, "VALIDATION_FAILED", "password " + wrong.getValue());
        }
    }

    /** The one text that is not trimmed. Losing a space would lock its owner out of every client that keeps it. */
    @Test
    void takesPasswordsExactlyAsTyped() {
        String typed = "  cheie dinamometrică ";
        String email = register(typed);
        assertSignsInOnlyWith(email, typed);

        Session caller = shops.signIn(email, typed);
        String colleague = newEmail();
        api.post("/auth/invitations/accept")
                .json(Bodies.with(Bodies.acceptance(shops.invite(caller, colleague, "MECHANIC")), "password", typed))
                .send()
                .expect(204);
        assertSignsInOnlyWith(colleague, typed);
        String forgotten = "  cheie nouă dinamometrică ";
        api.post("/auth/password-reset/confirm")
                .json(Bodies.with(Bodies.passwordReset(shops.askForNewPassword(colleague)), "newPassword", forgotten))
                .send()
                .expect(204);
        assertSignsInOnlyWith(colleague, forgotten);

        String next = " altă cheie dinamometrică  ";
        changePassword(caller, typed.strip(), next)
                .expectError(400, "VALIDATION_FAILED", "currentPassword INCORRECT_PASSWORD");
        changePassword(caller, typed, next).expect(204);
        assertSignsInOnlyWith(email, next);
    }

    @Test
    void takesTheYearFromTheCalendarOfTheShop() {
        clock.moveTo(Instant.parse("2026-12-31T21:58:00Z"));
        Session caller = shops.registerOwner();
        carOf(caller, 2028).expectError(400, "VALIDATION_FAILED", "year OUT_OF_RANGE");

        // A minute into 2027 in Bucharest. In UTC it is still 2026.
        clock.moveTo(Instant.parse("2026-12-31T22:01:00Z"));
        carOf(caller, 2028).expect(201);
        carOf(caller, 2029).expectError(400, "VALIDATION_FAILED", "year OUT_OF_RANGE");
    }

    @Test
    void keepsTextAsItWasTyped() {
        Session caller = shops.registerOwner();
        String text = "Plăcuțe față 🚗, \"OE\" \\ <b>½</b> 100%_\n\t– gata; 'ok'";
        Map<String, Object> work = Bodies.newWork(shops.addVehicle(caller), caller.userId());

        UUID id = api.post("/service-records")
                .as(caller)
                .json(Bodies.with(work, "description", "  " + text + "\n"))
                .send()
                .expect(201)
                .id();

        JsonNode stored =
                api.get("/service-records/" + id).as(caller).send().expect(200).json();
        assertThat(stored.get("description").stringValue()).isEqualTo(text);
    }

    /**
     * In an order in which each one still works after those before it.
     *
     * @param newcomer gets a shop from one of them
     */
    private Map<String, Request> requestsOf(Session caller, String newcomer) {
        Session forgetful = shops.addColleague(caller, "MECHANIC");
        Session moving = shops.addColleague(caller, "MECHANIC");
        String newAddress = shops.askForNewEmail(moving, newEmail());
        String invitation = shops.invite(caller, newEmail(), "MECHANIC");
        UUID colleague = shops.addColleague(caller, "MECHANIC").userId();
        UUID customer = shops.addCustomer(caller, "Ana Pop");
        UUID vehicle = shops.addVehicle(caller);
        UUID soldVehicle = shops.addVehicle(caller);
        UUID work = shops.addWork(caller, vehicle);
        String refreshed =
                shops.signInOnMobile(caller.email(), caller.password()).refreshToken();
        String signedOut =
                shops.signInOnMobile(caller.email(), caller.password()).refreshToken();
        var signIn = Bodies.signIn(caller.email(), caller.password());

        Map<String, Request> valid = new LinkedHashMap<>();
        valid.put("POST /auth/register", new Request("/auth/register", Bodies.registration(newEmail()), 202));
        String registration = shops.askForShop(newcomer);
        valid.put("POST /auth/register/lookup", new Request("/auth/register/lookup", Bodies.link(registration), 200));
        valid.put(
                "POST /auth/register/confirm",
                new Request("/auth/register/confirm", Bodies.newShop(registration), 204));
        valid.put(
                "POST /auth/password-reset",
                new Request("/auth/password-reset", new HashMap<>(Map.of("email", caller.email())), 202));
        valid.put(
                "POST /auth/password-reset/confirm",
                new Request(
                        "/auth/password-reset/confirm",
                        Bodies.passwordReset(shops.askForNewPassword(forgetful.email())),
                        204));
        valid.put(
                "POST /auth/email-change/lookup",
                new Request("/auth/email-change/lookup", Bodies.link(newAddress), 200));
        valid.put(
                "POST /auth/email-change/confirm",
                new Request(
                        "/auth/email-change/confirm", Bodies.emailConfirmation(newAddress, moving.password()), 204));
        valid.put(
                "POST /auth/invitations/lookup", new Request("/auth/invitations/lookup", Bodies.link(invitation), 200));
        valid.put(
                "POST /auth/invitations/accept",
                new Request("/auth/invitations/accept", Bodies.acceptance(invitation), 204));
        valid.put("POST /auth/login", new Request("/auth/login", signIn, 200));
        valid.put("POST /auth/mobile/login", new Request("/auth/mobile/login", signIn, 200));
        valid.put("POST /auth/mobile/refresh", new Request("/auth/mobile/refresh", Bodies.refresh(refreshed), 200));
        valid.put("POST /auth/mobile/logout", new Request("/auth/mobile/logout", Bodies.refresh(signedOut), 204));
        valid.put("POST /invitations", new Request("/invitations", Bodies.invitation(newEmail()), 201));
        valid.put("PUT /users/me", new Request("/users/me", Bodies.ownChange(0), 200));
        valid.put(
                "POST /users/me/email-change",
                new Request("/users/me/email-change", Bodies.emailChange(newEmail(), caller.password()), 202));
        valid.put("PUT /users/{id}", new Request("/users/" + colleague, Bodies.colleagueChange(0), 200));
        valid.put("PUT /shop", new Request("/shop", Bodies.shopChange(0), 200));
        valid.put("POST /customers", new Request("/customers", Bodies.newCustomer(), 201));
        valid.put("PUT /customers/{id}", new Request("/customers/" + customer, Bodies.customerChange(0), 200));
        valid.put(
                "POST /customers/{id}/erasure",
                new Request(
                        "/customers/" + shops.addCustomer(caller, "Dan Rus") + "/erasure",
                        Bodies.erasure(caller.password()),
                        204));
        valid.put(
                "POST /vehicles",
                new Request("/vehicles", Bodies.with(Bodies.newVehicle(), "customerId", customer), 201));
        valid.put("PUT /vehicles/{id}", new Request("/vehicles/" + vehicle, withAReason(Bodies.vehicleChange(0)), 200));
        valid.put(
                "POST /vehicles/vin-check",
                new Request("/vehicles/vin-check", Bodies.vinCheck("UU1KSD0A658000001"), 200));
        valid.put(
                "PUT /vehicles/{id}/customer",
                new Request(
                        "/vehicles/" + soldVehicle + "/customer", Bodies.ownerChange(customer, "TRANSFER", 0), 200));
        valid.put(
                "POST /service-records",
                new Request("/service-records", withAReason(Bodies.newWork(vehicle, caller.userId())), 201));
        valid.put(
                "PUT /service-records/{id}",
                new Request("/service-records/" + work, withAReason(Bodies.workChange(caller.userId(), 0)), 200));
        valid.put("POST /job-templates", new Request("/job-templates", Bodies.newTemplate(), 201));
        valid.put(
                "PUT /job-templates/{id}",
                new Request("/job-templates/" + shops.addTemplate(caller), Bodies.templateChange(0), 200));
        valid.put(
                "PUT /vehicles/{id}/maintenance/{jobTemplateId}",
                new Request(
                        shops.addMaintenance(caller, shops.addVehicle(caller), shops.addTemplate(caller)),
                        Bodies.with(Bodies.maintenance(), "version", 0),
                        200));
        valid.put(
                "POST /appointments",
                new Request("/appointments", Bodies.with(Bodies.newAppointment(), "mechanicId", caller.userId()), 201));
        valid.put(
                "PUT /appointments/{id}",
                new Request("/appointments/" + shops.addAppointment(caller), Bodies.appointmentChange(0), 200));
        valid.put(
                "POST /time-off",
                new Request("/time-off", Bodies.with(Bodies.newTimeOff(), "mechanicId", caller.userId()), 201));
        valid.put("PUT /shop/settings", new Request("/shop/settings", Bodies.settingsChange(-1), 200));
        valid.put("POST /share-links", new Request("/share-links", Bodies.newShareLink(vehicle), 201));
        String shared = shops.share(caller, vehicle);
        String linked = messenger.sendALink(caller.shopId(), customer, vehicle);
        valid.put("POST /messages/link/lookup", new Request("/messages/link/lookup", Bodies.link(linked), 200));
        valid.put("POST /messages/link/stop", new Request("/messages/link/stop", Bodies.link(linked), 204));
        valid.put("POST /share/report", new Request("/share/report", Bodies.link(shared), 200));
        valid.put("POST /share/report.pdf", new Request("/share/report.pdf", Bodies.link(shared), 200));
        valid.put(
                "PUT /users/me/password",
                new Request(
                        "/users/me/password",
                        Bodies.passwordChange(caller.password(), "alta-cheie-dinamometrica"),
                        204));
        valid.put(
                "PUT /users/me/push-device",
                new Request("/users/me/push-device", Bodies.pushDevice("ANDROID", "phone-" + UUID.randomUUID()), 204));
        // Everything about it is right, and still the only owner has to close the shop.
        valid.put(
                "POST /users/me/deletion",
                new Request("/users/me/deletion", Bodies.accountDeletion("alta-cheie-dinamometrica"), 409));
        String elsewhere = "/admin/shops/" + shops.registerOwner().shopId();
        valid.put(
                "POST /admin/sessions",
                new Request("/admin/sessions", Bodies.signIn(admins.create(), TestAdmins.PASSWORD), 201));
        valid.put(
                "POST /admin/shops/{id}/suspend",
                new Request(elsewhere + "/suspend", Map.of("reason", "Trimite spam", "version", 0), 200));
        valid.put(
                "POST /admin/shops/{id}/reactivate",
                new Request(elsewhere + "/reactivate", Map.of("reason", "S-a lămurit", "version", 1), 200));
        valid.put(
                "POST /admin/shops/{id}/messages/block",
                new Request(elsewhere + "/messages/block", Map.of("reason", "Trimite spam", "version", 2), 200));
        valid.put(
                "POST /admin/shops/{id}/messages/allow",
                new Request(elsewhere + "/messages/allow", Map.of("reason", "S-a lămurit", "version", 3), 200));
        // The texts are a draft here.
        valid.put("PUT /shop/terms", new Request("/shop/terms", Map.of("version", "2027-02-01"), 409));
        // As it is already, so that nothing is switched off for the others.
        valid.put(
                "PUT /admin/features/{feature}",
                new Request("/admin/features/SMS", Map.of("enabled", true, "reason", "S-a lămurit"), 200));
        // After this one nothing else works.
        valid.put("POST /shop/closure", new Request("/shop/closure", Bodies.closure("alta-cheie-dinamometrica"), 200));
        return valid;
    }

    /** So that every mileage within the limits can be saved. */
    private static Map<String, Object> withAReason(Map<String, Object> body) {
        return Bodies.with(body, "mileageOverrideReason", "Alt kilometraj la bord");
    }

    private static List<Field> fields() {
        Map<String, Field> fields = new TreeMap<>();
        ApiDescription.contract().forEach((place, value) -> {
            Matcher fact = FACT.matcher(place);
            if (fact.matches()) {
                String name = fact.group(2).replace(" [] ", "[0]").replace(" ", "");
                fields.computeIfAbsent(
                                fact.group(1) + " " + name, key -> new Field(fact.group(1), name, new TreeMap<>()))
                        .rules()
                        .put(fact.group(3), value);
            }
        });
        return List.copyOf(fields.values());
    }

    private Request requestFor(String endpoint) {
        Request request = requests.get(endpoint);
        assertThat(request).as("No request for " + endpoint).isNotNull();
        return request;
    }

    private ApiClient.Call call(Session caller, String endpoint, Request request) {
        ApiClient.Call call = api.call(endpoint.split(" ")[0], request.path());
        return endpoint.contains(" /admin/")
                ? call.header("Authorization", "Bearer " + admins.signIn())
                : call.as(caller);
    }

    private void assertSignsInOnlyWith(String email, String password) {
        signIn(email, password).expect(200);
        signIn(email, password.strip()).expectError(401, "INVALID_CREDENTIALS");
    }

    private ApiResponse changePassword(Session caller, String current, String next) {
        return api.put("/users/me/password")
                .as(caller)
                .json(Bodies.passwordChange(current, next))
                .send();
    }

    private ApiResponse carOf(Session caller, int year) {
        return api.post("/vehicles")
                .as(caller)
                .json(Bodies.with(Bodies.newVehicle(), "year", year))
                .send();
    }

    private String register(String password) {
        String email = newEmail();
        shops.register(email, password);
        return email;
    }

    private ApiResponse signIn(String email, String password) {
        return api.post("/auth/login").json(Bodies.signIn(email, password)).send();
    }

    private static String shown(Object value) {
        String text = value == LEFT_OUT ? "left out" : String.valueOf(value).replace("\0", "NUL");
        return text.length() > 40 ? text.length() + " letters" : text;
    }
}
