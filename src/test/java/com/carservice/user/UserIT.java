package com.carservice.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.LeakedPasswordService;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.Team;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class UserIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Test
    void addsAColleagueWhoCanSignIn() {
        Session owner = shops.registerOwner();
        String email = newEmail();

        JsonNode created = create(owner, "Ioana Rusu", email.toUpperCase(), "READ_ONLY")
                .expect(201)
                .json();

        assertThat(created.propertyNames())
                .containsExactlyInAnyOrder(
                        "id", "fullName", "email", "role", "active", "createdAt", "updatedAt", "version");
        assertThat(created.get("email").stringValue()).isEqualTo(email);
        assertThat(created.get("active").booleanValue()).isTrue();
        assertThat(get(owner, created.get("id").stringValue()).expect(200).json())
                .isEqualTo(created);
        Session colleague = shops.signIn(email, TestShops.PASSWORD);
        assertThat(colleague.shopId()).isEqualTo(owner.shopId());
        JsonNode me = api.get("/users/me").as(colleague).send().expect(200).json();
        assertThat(me.get("fullName").stringValue()).isEqualTo("Ioana Rusu");
        assertThat(me.get("role").stringValue()).isEqualTo("READ_ONLY");
    }

    @Test
    void refusesAnEmailThatIsTakenInAnotherShop() {
        Session elsewhere = shops.registerOwner();

        create(shops.registerOwner(), "Ana Pop", elsewhere.email(), "MECHANIC")
                .expectError(409, "EMAIL_TAKEN", "email TAKEN");
    }

    @Test
    void refusesALeakedInitialPassword() {
        api.post("/users")
                .as(shops.registerOwner())
                .json(Map.of(
                        "fullName",
                        "Ana Pop",
                        "email",
                        newEmail(),
                        "role",
                        "MECHANIC",
                        "password",
                        LeakedPasswordService.LEAKED))
                .send()
                .expectError(400, "VALIDATION_FAILED", "password BREACHED_PASSWORD");
    }

    @Test
    void listsTheTeamInRomanianOrderAndInPages() {
        Session owner = shops.registerOwner();
        for (String name : List.of("Zamfir Ene", "Țurcanu Mihai", "Tănase Dan", "Îngeraș Ion", "Ivan Radu")) {
            create(owner, name, newEmail(), "MECHANIC").expect(201);
        }

        assertThat(names(owner, "/users"))
                .containsExactly(
                        "Ivan Radu", "Îngeraș Ion", "Ștefan Moldovan", "Tănase Dan", "Țurcanu Mihai", "Zamfir Ene");
        assertThat(names(owner, "/users?size=2&page=1&direction=DESC"))
                .containsExactly("Tănase Dan", "Ștefan Moldovan");
        JsonNode page = api.get("/users?size=4&page=1&sort=CREATED_AT")
                .as(owner)
                .send()
                .expect(200)
                .json();
        assertThat(page.get("page").intValue()).isEqualTo(1);
        assertThat(page.get("size").intValue()).isEqualTo(4);
        assertThat(page.get("totalItems").longValue()).isEqualTo(6);
        assertThat(page.get("totalPages").intValue()).isEqualTo(2);
        assertThat(names(owner, "/users?page=9")).isEmpty();
    }

    @Test
    void appliesANewRoleFromTheNextRequest() {
        Team team = shops.registerTeam();
        api.get("/users").as(team.mechanic()).send().expectError(403, "FORBIDDEN");

        update(team.owner(), team.mechanic(), "OWNER", true, 0).expect(200);

        api.get("/users").as(team.mechanic()).send().expect(200);
    }

    @Test
    void endsTheSessionsOfADeactivatedColleague() {
        Team team = shops.registerTeam();
        Session mechanic = team.mechanic();

        JsonNode updated =
                update(team.owner(), mechanic, "MECHANIC", false, 0).expect(200).json();

        assertThat(updated.get("active").booleanValue()).isFalse();
        assertThat(updated.get("version").intValue()).isEqualTo(1);
        api.get("/shop").as(mechanic).send().expectError(401, "UNAUTHENTICATED");
        login(mechanic.email(), mechanic.password()).expectError(403, "ACCOUNT_DISABLED");
        login(mechanic.email(), "gresit").expectError(401, "INVALID_CREDENTIALS");

        update(team.owner(), mechanic, "MECHANIC", true, 1).expect(200);
        api.get("/shop").as(mechanic).send().expectError(401, "UNAUTHENTICATED");
        login(mechanic.email(), mechanic.password()).expect(200);
    }

    @Test
    void removesAColleagueAndFreesTheEmail() {
        Team team = shops.registerTeam();
        Session mechanic = team.mechanic();

        delete(team.owner(), mechanic).expect(204);

        api.get("/shop").as(mechanic).send().expectError(401, "UNAUTHENTICATED");
        login(mechanic.email(), mechanic.password()).expectError(401, "INVALID_CREDENTIALS");
        get(team.owner(), mechanic.userId().toString()).expectError(404, "USER_NOT_FOUND");
        delete(team.owner(), mechanic).expectError(404, "USER_NOT_FOUND");
        assertThat(names(team.owner(), "/users")).hasSize(2);
        create(shops.registerOwner(), "Vlad Câmpean", mechanic.email(), "MECHANIC")
                .expect(201);
    }

    @Test
    void keepsTheLastActiveOwner() {
        Team team = shops.registerTeam();
        Session owner = team.owner();
        Session second = shops.addColleague(owner, "OWNER");
        update(owner, second, "OWNER", false, 0).expect(200);

        update(owner, owner, "MECHANIC", true, 0).expectError(409, "LAST_OWNER");
        update(owner, owner, "OWNER", false, 0).expectError(409, "LAST_OWNER");
        delete(owner, owner).expectError(409, "LAST_OWNER");

        JsonNode unchanged = get(owner, owner.userId().toString()).expect(200).json();
        assertThat(unchanged.get("role").stringValue()).isEqualTo("OWNER");
        assertThat(unchanged.get("version").intValue()).isZero();
        update(owner, second, "OWNER", true, 1).expect(200);
        delete(owner, owner).expect(204);
    }

    @Test
    void keepsOneOwnerWhenTwoDemoteEachOther() {
        for (int round = 0; round < 5; round++) {
            Session one = shops.registerOwner();
            Session other = shops.addColleague(one, "OWNER");

            List<Integer> answers = Race.between(
                            () -> update(one, other, "MECHANIC", true, 0),
                            () -> update(other, one, "MECHANIC", true, 0))
                    .stream()
                    .map(ApiResponse::status)
                    .toList();

            assertThat(answers).containsOnlyOnce(200).containsAnyOf(409, 403);
        }
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        Team team = shops.registerTeam();
        update(team.owner(), team.mechanic(), "READ_ONLY", true, 0).expect(200);

        update(team.owner(), team.mechanic(), "OWNER", true, 0).expectError(409, "STALE_VERSION");
    }

    @Test
    void acceptsOneOfTwoUpdatesOfTheSameVersion() {
        Team team = shops.registerTeam();

        List<Integer> answers = Race.of(4, () -> update(team.owner(), team.mechanic(), "READ_ONLY", true, 0)).stream()
                .map(ApiResponse::status)
                .toList();

        assertThat(answers).containsOnlyOnce(200).containsOnly(200, 409);
    }

    @Test
    void treatsAColleagueOfAnotherShopAsMissing() {
        Session stranger = shops.registerTeam().mechanic();
        Session owner = shops.registerOwner();
        String missing = UUID.randomUUID().toString();

        assertThat(withoutRequestId(get(owner, stranger.userId().toString()).expectError(404, "USER_NOT_FOUND")))
                .isEqualTo(withoutRequestId(get(owner, missing).expectError(404, "USER_NOT_FOUND")));
        update(owner, stranger, "READ_ONLY", false, 0).expectError(404, "USER_NOT_FOUND");
        delete(owner, stranger).expectError(404, "USER_NOT_FOUND");
        api.get("/shop").as(stranger).send().expect(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MECHANIC", "READ_ONLY"})
    void leavesTheTeamToOwners(String role) {
        Team team = shops.registerTeam();
        Session caller = team.withRole(role);

        api.get("/users").as(caller).send().expectError(403, "FORBIDDEN");
        create(caller, "Ana Pop", newEmail(), "OWNER").expectError(403, "FORBIDDEN");
        get(caller, caller.userId().toString()).expectError(403, "FORBIDDEN");
        update(caller, caller, "OWNER", true, 0).expectError(403, "FORBIDDEN");
        delete(caller, team.owner()).expectError(403, "FORBIDDEN");
    }

    @Test
    void namesEveryWrongField() {
        Session owner = shops.registerOwner();

        api.post("/users")
                .as(owner)
                .json(Map.of("fullName", "", "email", "x@", "password", "ș".repeat(37)))
                .send()
                .expectError(
                        400,
                        "VALIDATION_FAILED",
                        "email INVALID_FORMAT",
                        "fullName REQUIRED",
                        "password TOO_LONG",
                        "role REQUIRED");
        create(owner, "Ana Pop", newEmail(), "BOSS").expectError(400, "VALIDATION_FAILED", "role INVALID_VALUE");
        get(owner, "abc").expectError(400, "VALIDATION_FAILED", "id INVALID_FORMAT");
    }

    @ParameterizedTest
    @CsvSource({
        "size=101, size OUT_OF_RANGE",
        "size=0, size OUT_OF_RANGE",
        "size=many, size INVALID_FORMAT",
        "size=99999999999, size OUT_OF_RANGE",
        "page=-1, page OUT_OF_RANGE",
        "page=10001, page OUT_OF_RANGE",
        "sort=PASSWORD, sort INVALID_VALUE",
        "sort=0, sort INVALID_VALUE",
        "direction=up, direction INVALID_VALUE"
    })
    void refusesAWrongPageRequest(String query, String fieldError) {
        api.get("/users?" + query).as(shops.registerOwner()).send().expectError(400, "VALIDATION_FAILED", fieldError);
    }

    @Test
    void countsABlankParameterAsLeftOut() {
        JsonNode page = api.get("/users?size=&page=%20&sort=&direction=%20")
                .as(shops.registerOwner())
                .send()
                .expect(200)
                .json();

        assertThat(page.get("size").intValue()).isEqualTo(20);
    }

    private ApiResponse create(Session caller, String fullName, String email, String role) {
        return api.post("/users")
                .as(caller)
                .json(Map.of("fullName", fullName, "email", email, "role", role, "password", TestShops.PASSWORD))
                .send();
    }

    private ApiResponse get(Session caller, String id) {
        return api.get("/users/" + id).as(caller).send();
    }

    private ApiResponse update(Session caller, Session colleague, String role, boolean active, int version) {
        return api.put("/users/" + colleague.userId())
                .as(caller)
                .json(Map.of("fullName", "Vlad Câmpean", "role", role, "active", active, "version", version))
                .send();
    }

    private ApiResponse delete(Session caller, Session colleague) {
        return api.delete("/users/" + colleague.userId()).as(caller).send();
    }

    private ApiResponse login(String email, String password) {
        return api.post("/auth/login")
                .json(Map.of("email", email, "password", password))
                .send();
    }

    private List<String> names(Session caller, String path) {
        JsonNode items = api.get(path).as(caller).send().expect(200).json().get("items");
        return StreamSupport.stream(items.spliterator(), false)
                .map(user -> user.get("fullName").stringValue())
                .toList();
    }

    private static String withoutRequestId(ApiResponse response) {
        return response.text().replaceAll("\"requestId\":\"[^\"]+\"", "");
    }

    private static String newEmail() {
        return "coleg-" + UUID.randomUUID() + "@shop.test";
    }
}
