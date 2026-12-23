package com.carservice.support;

import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Registers shops through the API and signs people in. */
public final class TestShops {

    public static final String PASSWORD = "cheie-dinamometrica";

    private final ApiClient api;

    TestShops(ApiClient api) {
        this.api = api;
    }

    /** A new shop of its own for the calling test, with its owner signed in on the web. */
    public Session registerOwner() {
        String email = "owner-" + UUID.randomUUID() + "@shop.test";
        api.post("/auth/register")
                .json(Map.of(
                        "shopName",
                        "Atelier Nord",
                        "fullName",
                        "Ștefan Moldovan",
                        "email",
                        email,
                        "password",
                        PASSWORD))
                .send()
                .expect(201);
        return signIn(email, PASSWORD);
    }

    /** A new shop with one signed-in person per role. */
    public Team registerTeam() {
        Session owner = registerOwner();
        return new Team(owner, addColleague(owner, "MECHANIC"), addColleague(owner, "READ_ONLY"));
    }

    public Session addColleague(Session owner, String role) {
        String email = role.toLowerCase().replace('_', '-') + "-" + UUID.randomUUID() + "@shop.test";
        api.post("/users")
                .as(owner)
                .json(Map.of("fullName", "Vlad Câmpean", "email", email, "role", role, "password", PASSWORD))
                .send()
                .expect(201);
        return signIn(email, PASSWORD);
    }

    public UUID addVehicle(Session caller) {
        return api.post("/vehicles")
                .as(caller)
                .json(Bodies.newVehicle())
                .send()
                .expect(201)
                .id();
    }

    /** Done by the caller. */
    public UUID addWork(Session caller, UUID vehicle) {
        return api.post("/service-records")
                .as(caller)
                .json(Bodies.newWork(vehicle, caller.userId()))
                .send()
                .expect(201)
                .id();
    }

    public Session signIn(String email, String password) {
        ApiResponse response = api.post("/auth/login")
                .json(Map.of("email", email, "password", password))
                .send()
                .expect(200);
        return session(response.json(), email, password, response.cookie("refresh_token"));
    }

    public Session signInOnMobile(String email, String password) {
        JsonNode body = api.post("/auth/mobile/login")
                .json(Map.of("email", email, "password", password))
                .send()
                .expect(200)
                .json();
        return session(body, email, password, body.get("refreshToken").stringValue());
    }

    private static Session session(JsonNode body, String email, String password, String refreshToken) {
        JsonNode user = body.get("user");
        return new Session(
                UUID.fromString(user.get("shop").get("id").stringValue()),
                UUID.fromString(user.get("id").stringValue()),
                email,
                password,
                body.get("accessToken").stringValue(),
                refreshToken);
    }
}
