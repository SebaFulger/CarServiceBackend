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
import static com.carservice.support.Bodies.registration;
import static com.carservice.support.Bodies.settingsChange;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.signIn;
import static com.carservice.support.Bodies.templateChange;
import static com.carservice.support.Bodies.vehicleChange;
import static com.carservice.support.Bodies.vinCheck;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.message.Messenger;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiClient.Call;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.RegisteredEndpoints;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.Team;
import com.carservice.support.TestAdmins;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * The table of roles in docs/architecture.md, cell by cell. Every request is valid and aims at something that
 * exists, so only the caller decides. An endpoint that is not in the table fails the build.
 */
@IntegrationTest
@TestInstance(Lifecycle.PER_CLASS)
class RolesIT {

    private static final List<String> CALLERS = List.of("OWNER", "MECHANIC", "READ_ONLY", "ANONYMOUS");

    /** The status each caller gets, in the order above. */
    private static final String TABLE = """
            GET /health                   | 204 204 204 204
            GET /features                 | 200 200 200 200
            GET /legal/{document}         | 200 200 200 200
            POST /auth/register           | 202 202 202 202
            POST /auth/register/lookup    | 200 200 200 200
            POST /auth/register/confirm   | 204 204 204 204
            POST /auth/password-reset     | 202 202 202 202
            POST /auth/password-reset/confirm | 204 204 204 204
            POST /auth/email-change/lookup | 200 200 200 200
            POST /auth/email-change/confirm | 204 204 204 204
            POST /auth/invitations/lookup | 200 200 200 200
            POST /auth/invitations/accept | 204 204 204 204
            GET /auth/csrf                | 204 204 204 204
            POST /auth/login              | 200 200 200 200
            POST /auth/mobile/login       | 200 200 200 200
            POST /auth/refresh            | 200 200 200 401
            POST /auth/logout             | 204 204 204 204
            POST /auth/mobile/refresh     | 200 200 200 401
            POST /auth/mobile/logout      | 204 204 204 204
            GET /users/me                 | 200 200 200 401
            PUT /users/me                 | 200 200 200 401
            POST /users/me/email-change   | 202 202 202 401
            PUT /users/me/password        | 204 204 204 401
            POST /users/me/deletion       | 204 204 204 401
            PUT /users/me/push-device     | 204 204 204 401
            DELETE /users/me/push-device  | 204 204 204 401
            GET /users                    | 200 403 403 401
            GET /users/{id}               | 200 403 403 401
            PUT /users/{id}               | 200 403 403 401
            DELETE /users/{id}            | 204 403 403 401
            GET /invitations              | 200 403 403 401
            POST /invitations             | 201 403 403 401
            DELETE /invitations/{id}      | 204 403 403 401
            GET /shop                     | 200 200 200 401
            PUT /shop                     | 200 403 403 401
            PUT /shop/terms               | 409 403 403 401
            POST /shop/closure            | 200 403 403 401
            DELETE /shop/logo             | 204 403 403 401
            PUT /uploads/logo             | 200 403 403 401
            POST /uploads/attachments     | 201 201 403 401
            GET /attachments              | 200 200 200 401
            DELETE /attachments/{id}      | 204 204 403 401
            GET /customers                | 200 200 200 401
            POST /customers               | 201 201 403 401
            GET /customers/{id}           | 200 200 200 401
            PUT /customers/{id}           | 200 200 403 401
            POST /customers/{id}/archive  | 200 200 403 401
            POST /customers/{id}/restore  | 200 200 403 401
            GET /customers/{id}/erasure   | 200 403 403 401
            POST /customers/{id}/erasure  | 204 403 403 401
            GET /customers/{id}/export    | 200 403 403 401
            GET /vehicles                 | 200 200 200 401
            POST /vehicles                | 201 201 403 401
            GET /vehicles/{id}            | 200 200 200 401
            PUT /vehicles/{id}            | 200 200 403 401
            DELETE /vehicles/{id}         | 204 403 403 401
            POST /vehicles/vin-check      | 200 200 403 401
            PUT /vehicles/{id}/customer   | 200 200 403 401
            GET /vehicles/{id}/maintenance | 200 200 200 401
            PUT /vehicles/{id}/maintenance/{jobTemplateId} | 200 200 403 401
            DELETE /vehicles/{id}/maintenance/{jobTemplateId} | 204 204 403 401
            GET /appointments             | 200 200 200 401
            POST /appointments            | 201 201 403 401
            GET /appointments/{id}        | 200 200 200 401
            PUT /appointments/{id}        | 200 200 403 401
            POST /time-off                | 201 403 403 401
            DELETE /time-off/{id}         | 204 403 403 401
            GET /shop/settings            | 200 200 200 401
            PUT /shop/settings            | 200 403 403 401
            GET /shop/settings/messages   | 200 403 403 401
            GET /appointments/{id}/outlook | 200 200 200 401
            GET /vehicles/{id}/outlook    | 200 200 200 401
            GET /customers/{id}/reach     | 200 200 200 401
            GET /reminders                | 200 200 200 401
            POST /vehicles/{id}/told      | 204 204 403 401
            GET /messages                 | 200 200 200 401
            POST /messages/link/lookup    | 200 200 200 200
            POST /messages/link/stop      | 204 204 204 204
            GET /today                    | 200 200 200 401
            GET /reports/work             | 200 403 200 401
            GET /service-records          | 200 200 200 401
            POST /service-records         | 201 201 403 401
            GET /service-records/{id}     | 200 200 200 401
            PUT /service-records/{id}     | 200 200 403 401
            DELETE /service-records/{id}  | 204 403 403 401
            GET /vehicles/{id}/report.pdf | 200 200 200 401
            GET /service-records/{id}/report.pdf | 200 200 200 401
            GET /job-templates            | 200 200 200 401
            POST /job-templates           | 201 403 403 401
            GET /job-templates/{id}       | 200 200 200 401
            PUT /job-templates/{id}       | 200 403 403 401
            DELETE /job-templates/{id}    | 204 403 403 401
            GET /share-links              | 200 200 403 401
            POST /share-links             | 201 201 403 401
            DELETE /share-links/{id}      | 204 204 403 401
            POST /share/report            | 200 200 200 200
            POST /share/report.pdf        | 200 200 200 200
            GET /exports/customers.csv    | 200 403 403 401
            GET /exports/vehicles.csv     | 200 403 403 401
            GET /exports/service-records.csv | 200 403 403 401
            GET /search                   | 200 200 200 401
            GET /offline-copy             | 200 200 200 401
            GET /audit-log                | 200 403 403 401
            POST /admin/sessions          | 201 201 201 201
            DELETE /admin/sessions/current | 401 401 401 401
            GET /admin/shops              | 401 401 401 401
            GET /admin/shops/{id}         | 401 401 401 401
            POST /admin/shops/{id}/suspend | 401 401 401 401
            POST /admin/shops/{id}/reactivate | 401 401 401 401
            POST /admin/shops/{id}/messages/block | 401 401 401 401
            POST /admin/shops/{id}/messages/allow | 401 401 401 401
            GET /admin/features           | 401 401 401 401
            PUT /admin/features/{feature} | 401 401 401 401
            """;

    private record Cell(String endpoint, String caller, int status) {}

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
    private RegisteredEndpoints endpoints;

    private Team team;

    @BeforeAll
    void registerTeam() {
        team = shops.registerTeam();
    }

    @ParameterizedTest
    @MethodSource("cells")
    void givesEachCallerWhatTheTableSays(Cell cell) {
        Call request = validRequest(cell);
        List<String> before = rows.of(team.owner().shopId());

        ApiResponse answer = request.send();

        switch (cell.status()) {
            case 401 -> answer.expectError(401, isRefresh(cell) ? "SESSION_ENDED" : "UNAUTHENTICATED");
            case 403 -> answer.expectError(403, "FORBIDDEN");
            default -> answer.expect(cell.status());
        }
        if (cell.status() >= 400) {
            assertThat(rows.of(team.owner().shopId())).isEqualTo(before);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "MECHANIC", "READ_ONLY"})
    void keepsThePlatformAreaClosedToEveryRole(String role) {
        for (String path : List.of("/admin", "/admin/shops", "/admin/shops/" + UUID.randomUUID())) {
            for (String method : List.of("GET", "POST", "PUT", "DELETE")) {
                api.call(method, path).as(team.withRole(role)).send().expectError(401, "UNAUTHENTICATED");
            }
        }
    }

    /** An empty page is a 200 as well. */
    @ParameterizedTest
    @ValueSource(strings = {"MECHANIC", "READ_ONLY"})
    void listsForEveryRoleWhatTheOwnerSees(String role) {
        addWork();
        addTemplate();
        for (String list : List.of("/customers", "/vehicles", "/service-records", "/job-templates")) {
            String seenByOwner =
                    api.get(list).as(team.owner()).send().expect(200).text();

            assertThat(api.get(list).as(team.withRole(role)).send().text())
                    .as(list)
                    .isEqualTo(seenByOwner);
        }
    }

    @Test
    void hasALineForEveryEndpoint() {
        assertThat(cells().map(Cell::endpoint).distinct()).containsExactlyInAnyOrderElementsOf(endpoints.names());
    }

    private static Stream<Cell> cells() {
        return TABLE.lines().flatMap(line -> {
            String[] parts = line.split(" *\\| ");
            String[] statuses = parts[1].split(" ");
            return Stream.of(0, 1, 2, 3).map(i -> new Cell(parts[0], CALLERS.get(i), Integer.parseInt(statuses[i])));
        });
    }

    private static boolean isRefresh(Cell cell) {
        return cell.endpoint().endsWith("/refresh");
    }

    /** Creates what the request aims at first, so that it would work if the role allowed it. */
    private Call validRequest(Cell cell) {
        boolean anonymous = cell.caller().equals("ANONYMOUS");
        Session caller = anonymous ? team.owner() : team.withRole(cell.caller());
        if (cell.equals(new Cell("POST /shop/closure", "OWNER", 200))) {
            // Closing the shop of the others would end this test.
            caller = shops.registerOwner();
        }
        if (cell.endpoint().equals("POST /users/me/deletion") && !anonymous) {
            // For the same reason.
            caller = shops.addColleague(team.owner(), cell.caller());
        }
        Call request = switch (cell.endpoint()) {
            case "POST /auth/register" -> api.post("/auth/register").json(registration(newEmail()));
            case "POST /auth/register/lookup" -> api.post(pathOf(cell)).json(link(shops.askForShop(newEmail())));
            case "POST /auth/register/confirm" -> api.post(pathOf(cell)).json(newShop(shops.askForShop(newEmail())));
            case "POST /auth/password-reset" -> api.post(pathOf(cell)).json(Map.of("email", caller.email()));
            case "POST /auth/password-reset/confirm" ->
                api.post(pathOf(cell))
                        .json(passwordReset(
                                shops.askForNewPassword(newColleague().email())));
            case "POST /auth/email-change/lookup" ->
                api.post(pathOf(cell)).json(link(shops.askForNewEmail(newColleague(), newEmail())));
            case "POST /auth/email-change/confirm" -> {
                Session colleague = newColleague();
                yield api.post(pathOf(cell))
                        .json(emailConfirmation(shops.askForNewEmail(colleague, newEmail()), colleague.password()));
            }
            case "POST /auth/invitations/lookup" -> api.post(pathOf(cell)).json(link(invite()));
            case "POST /auth/invitations/accept" -> api.post(pathOf(cell)).json(acceptance(invite()));
            case "PUT /users/me" -> api.put("/users/me").json(ownChange(versionOf(caller)));
            case "POST /users/me/email-change" ->
                api.post(pathOf(cell)).json(emailChange(newEmail(), caller.password()));
            case "GET /legal/{document}" -> api.get("/legal/TERMS?language=RO");
            // The texts are a draft here, and nobody can accept that. TermsIT has those that count.
            case "PUT /shop/terms" -> api.put("/shop/terms").json(Map.of("version", "2027-02-01"));
            case "GET /auth/csrf" -> api.get("/auth/csrf");
            case "POST /auth/login" -> api.post("/auth/login").json(signIn(caller.email(), caller.password()));
            case "POST /auth/mobile/login" ->
                api.post("/auth/mobile/login").json(signIn(caller.email(), caller.password()));
            case "POST /auth/refresh", "POST /auth/logout" -> withCsrf(cell, anonymous ? null : caller);
            case "POST /auth/mobile/refresh", "POST /auth/mobile/logout" ->
                api.post(pathOf(cell)).json(refresh(anonymous ? "unknown" : phoneOf(caller)));
            case "GET /health",
                    "GET /features",
                    "GET /admin/features",
                    "GET /users/me",
                    "GET /users",
                    "GET /invitations",
                    "GET /shop",
                    "GET /customers",
                    "GET /vehicles",
                    "GET /service-records",
                    "GET /job-templates",
                    "GET /exports/customers.csv",
                    "GET /exports/vehicles.csv",
                    "GET /exports/service-records.csv",
                    "GET /audit-log" -> api.get(pathOf(cell));
            case "PUT /users/me/password" ->
                api.put("/users/me/password").json(passwordChange(caller.password(), caller.password()));
            case "POST /users/me/deletion" -> api.post("/users/me/deletion").json(accountDeletion(caller.password()));
            case "PUT /users/me/push-device" ->
                api.put("/users/me/push-device")
                        .json(pushDevice("IOS", UUID.randomUUID().toString()));
            case "DELETE /users/me/push-device" -> api.delete("/users/me/push-device");
            case "GET /users/{id}" -> api.get("/users/" + team.mechanic().userId());
            case "PUT /users/{id}" ->
                api.put("/users/" + newColleague().userId()).json(colleagueChange(0));
            case "DELETE /users/{id}" -> api.delete("/users/" + newColleague().userId());
            case "POST /invitations" -> api.post("/invitations").json(invitation(newEmail()));
            case "DELETE /invitations/{id}" -> api.delete("/invitations/" + openInvitation());
            case "PUT /shop" -> api.put("/shop").json(shopChange(versionOfTheShop()));
            case "POST /shop/closure" -> api.post("/shop/closure").json(closure(caller.password()));
            case "DELETE /shop/logo" -> api.delete("/shop/logo");
            case "PUT /uploads/logo" -> api.put("/uploads/logo").file("image/png", TestFiles.png());
            case "POST /uploads/attachments" ->
                api.post("/uploads/attachments?fileName=fata.jpg&vehicleId=" + addVehicle())
                        .file("image/jpeg", TestFiles.jpeg());
            case "GET /attachments" -> api.get("/attachments?vehicleId=" + addVehicle());
            // A mechanic may delete only what they have sent themselves. AttachmentIT has the rest.
            case "DELETE /attachments/{id}" ->
                api.delete("/attachments/"
                        + shops.addFile(cell.caller().equals("MECHANIC") ? caller : team.owner(), addVehicle()));
            // Not even the owner of the shop. AdminIT has what an admin gets.
            case "POST /admin/sessions" -> api.post(pathOf(cell)).json(signIn(admins.create(), TestAdmins.PASSWORD));
            case "DELETE /admin/sessions/current" -> api.delete(pathOf(cell));
            case "GET /admin/shops" -> api.get(pathOf(cell));
            case "PUT /admin/features/{feature}" ->
                api.put("/admin/features/UPLOADS").json(Map.of("enabled", false, "reason", "Depozitul e plin"));
            case "GET /admin/shops/{id}" ->
                api.get("/admin/shops/" + team.owner().shopId());
            case "POST /admin/shops/{id}/suspend",
                    "POST /admin/shops/{id}/reactivate",
                    "POST /admin/shops/{id}/messages/block",
                    "POST /admin/shops/{id}/messages/allow" ->
                api.post(pathOf(cell).replace("{id}", team.owner().shopId().toString()))
                        .json(Map.of("reason", "Trimite spam", "version", versionOfTheShop()));
            case "POST /customers" -> api.post("/customers").json(newCustomer());
            case "GET /customers/{id}" -> api.get("/customers/" + addCustomer());
            case "PUT /customers/{id}" -> api.put("/customers/" + addCustomer()).json(customerChange(0));
            case "GET /customers/{id}/erasure" -> api.get("/customers/" + addCustomer() + "/erasure");
            case "POST /customers/{id}/erasure" ->
                api.post(pathOf(cell).replace("{id}", addCustomer().toString())).json(erasure(caller.password()));
            case "GET /customers/{id}/export" -> api.get("/customers/" + addCustomer() + "/export");
            case "POST /customers/{id}/archive", "POST /customers/{id}/restore" ->
                api.post(pathOf(cell).replace("{id}", addCustomer().toString()));
            case "POST /vehicles" -> api.post("/vehicles").json(newVehicle());
            case "GET /vehicles/{id}" -> api.get("/vehicles/" + addVehicle());
            case "PUT /vehicles/{id}" -> api.put("/vehicles/" + addVehicle()).json(vehicleChange(0));
            case "POST /vehicles/vin-check" -> api.post("/vehicles/vin-check").json(vinCheck("UU1KSD0A658000001"));
            case "PUT /vehicles/{id}/customer" ->
                api.put("/vehicles/" + addVehicle() + "/customer").json(ownerChange(addCustomer(), "TRANSFER", 0));
            case "GET /vehicles/{id}/maintenance" -> api.get("/vehicles/" + addVehicle() + "/maintenance");
            case "PUT /vehicles/{id}/maintenance/{jobTemplateId}" ->
                api.put("/vehicles/" + addVehicle() + "/maintenance/" + addTemplate())
                        .json(maintenance());
            case "DELETE /vehicles/{id}/maintenance/{jobTemplateId}" ->
                api.delete(shops.addMaintenance(team.owner(), addVehicle(), addTemplate()));
            case "GET /appointments" -> api.get("/appointments?from=2027-01-11&to=2027-01-17");
            case "POST /appointments" -> api.post("/appointments").json(newAppointment());
            case "GET /appointments/{id}" -> api.get("/appointments/" + shops.addAppointment(team.owner()));
            case "PUT /appointments/{id}" ->
                api.put("/appointments/" + shops.addAppointment(team.owner())).json(appointmentChange(0));
            case "POST /time-off" -> api.post("/time-off").json(newTimeOff());
            case "DELETE /time-off/{id}" -> api.delete("/time-off/" + shops.addTimeOff(team.owner()));
            case "GET /reminders", "GET /today", "GET /messages" -> api.get(pathOf(cell));
            case "POST /vehicles/{id}/told" -> api.post("/vehicles/" + addVehicle() + "/told");
            case "POST /messages/link/lookup", "POST /messages/link/stop" -> {
                UUID customer = addCustomer();
                UUID vehicle = shops.addVehicle(team.owner(), customer);
                yield api.post(pathOf(cell))
                        .json(link(messenger.sendALink(team.owner().shopId(), customer, vehicle)));
            }
            case "GET /reports/work" -> api.get("/reports/work?from=2026-01-01&to=2026-12-31");
            case "GET /shop/settings", "GET /shop/settings/messages" -> api.get(pathOf(cell));
            case "GET /appointments/{id}/outlook" ->
                api.get("/appointments/" + shops.addAppointment(team.owner()) + "/outlook");
            case "GET /vehicles/{id}/outlook" -> api.get("/vehicles/" + addVehicle() + "/outlook");
            case "GET /customers/{id}/reach" -> api.get("/customers/" + addCustomer() + "/reach");
            // Nobody has saved any before the owner does.
            case "PUT /shop/settings" -> api.put("/shop/settings").json(settingsChange(-1));
            case "DELETE /vehicles/{id}" -> api.delete("/vehicles/" + addVehicle());
            case "POST /service-records" -> api.post("/service-records").json(newWork(addVehicle(), caller.userId()));
            case "GET /service-records/{id}" -> api.get("/service-records/" + addWork());
            case "PUT /service-records/{id}" ->
                api.put("/service-records/" + addWork())
                        .json(workChange(team.owner().userId(), 0));
            case "DELETE /service-records/{id}" -> api.delete("/service-records/" + addWork());
            case "GET /vehicles/{id}/report.pdf" -> api.get("/vehicles/" + addVehicle() + "/report.pdf");
            case "GET /service-records/{id}/report.pdf" -> api.get("/service-records/" + addWork() + "/report.pdf");
            case "GET /share-links" -> api.get("/share-links?vehicleId=" + addVehicle());
            case "POST /share-links" -> api.post("/share-links").json(newShareLink(addVehicle()));
            case "DELETE /share-links/{id}" -> api.delete("/share-links/" + addShareLink());
            case "POST /share/report", "POST /share/report.pdf" ->
                api.post(pathOf(cell)).json(link(shops.share(team.owner(), addVehicle())));
            case "GET /search" -> api.get("/search?q=dacia");
            case "GET /offline-copy" -> api.get("/offline-copy");
            case "POST /job-templates" -> api.post("/job-templates").json(newTemplate());
            case "GET /job-templates/{id}" -> api.get("/job-templates/" + addTemplate());
            case "PUT /job-templates/{id}" ->
                api.put("/job-templates/" + addTemplate()).json(templateChange(0));
            case "DELETE /job-templates/{id}" -> api.delete("/job-templates/" + addTemplate());
            default -> throw new AssertionError("No request for " + cell.endpoint());
        };
        return anonymous ? request : request.as(caller);
    }

    private static String pathOf(Cell cell) {
        return cell.endpoint().substring(cell.endpoint().indexOf(' ') + 1);
    }

    /** With a session of its own, because refreshing and signing out use it up. */
    private Call withCsrf(Cell cell, Session caller) {
        Call request = api.post(pathOf(cell)).csrf();
        return caller == null
                ? request
                : request.cookie(
                        "refresh_token",
                        shops.signIn(caller.email(), caller.password()).refreshToken());
    }

    private String phoneOf(Session caller) {
        return shops.signInOnMobile(caller.email(), caller.password()).refreshToken();
    }

    private Session newColleague() {
        return shops.addColleague(team.owner(), "MECHANIC");
    }

    private String invite() {
        return shops.invite(team.owner(), newEmail(), "MECHANIC");
    }

    private UUID openInvitation() {
        return api.post("/invitations")
                .as(team.owner())
                .json(invitation(newEmail()))
                .send()
                .expect(201)
                .id();
    }

    private int versionOf(Session caller) {
        return api.get("/users/me")
                .as(caller)
                .send()
                .expect(200)
                .json()
                .get("version")
                .intValue();
    }

    private UUID addCustomer() {
        return shops.addCustomer(team.owner(), "Ana Pop");
    }

    private UUID addVehicle() {
        return shops.addVehicle(team.owner());
    }

    private UUID addWork() {
        return shops.addWork(team.owner(), addVehicle());
    }

    private UUID addShareLink() {
        JsonNode created = api.post("/share-links")
                .as(team.owner())
                .json(newShareLink(addVehicle()))
                .send()
                .expect(201)
                .json();
        return UUID.fromString(created.get("link").get("id").stringValue());
    }

    private UUID addTemplate() {
        return shops.addTemplate(team.owner());
    }

    private int versionOfTheShop() {
        return api.get("/shop")
                .as(team.owner())
                .send()
                .expect(200)
                .json()
                .get("version")
                .intValue();
    }
}
