package com.carservice.support;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Registers shops through the API and signs people in. */
public final class TestShops {

    public static final String PASSWORD = "cheie-dinamometrica";

    private final ApiClient api;
    private final Mailbox mailbox;

    TestShops(ApiClient api, Mailbox mailbox) {
        this.api = api;
        this.mailbox = mailbox;
    }

    /** A new shop of its own for the calling test, with its owner signed in on the web. */
    public Session registerOwner() {
        String email = Bodies.newEmail();
        register(email, PASSWORD);
        return signIn(email, PASSWORD);
    }

    /** A new shop with one signed-in person per role. */
    public Team registerTeam() {
        Session owner = registerOwner();
        return new Team(owner, addColleague(owner, "MECHANIC"), addColleague(owner, "READ_ONLY"));
    }

    public void register(String email, String password) {
        api.post("/auth/register/confirm")
                .json(Bodies.with(Bodies.newShop(askForShop(email)), "password", password))
                .send()
                .expect(204);
    }

    /** @return the token from the email */
    public String askForShop(String email) {
        api.post("/auth/register").json(Bodies.registration(email)).send().expect(202);
        return mailbox.nextToken(email.toLowerCase());
    }

    public Session addColleague(Session owner, String role) {
        return addColleague(owner, role, "Ioana Rusu");
    }

    public Session addColleague(Session owner, String role, String fullName) {
        String email = Bodies.newEmail();
        api.post("/auth/invitations/accept")
                .json(Bodies.with(Bodies.acceptance(invite(owner, email, role)), "fullName", fullName))
                .send()
                .expect(204);
        return signIn(email, PASSWORD);
    }

    /** @return the token from the email */
    public String invite(Session owner, String email, String role) {
        api.post("/invitations")
                .as(owner)
                .json(Bodies.with(Bodies.invitation(email), "role", role))
                .send()
                .expect(201);
        return mailbox.nextToken(email);
    }

    /** @return the token from the email */
    public String askForNewPassword(String email) {
        api.post("/auth/password-reset").json(Map.of("email", email)).send().expect(202);
        return mailbox.nextToken(email);
    }

    /** @return the token from the email to the new address */
    public String askForNewEmail(Session caller, String newEmail) {
        api.post("/users/me/email-change")
                .as(caller)
                .json(Bodies.emailChange(newEmail, caller.password()))
                .send()
                .expect(202);
        return mailbox.nextToken(newEmail);
    }

    public UUID addCustomer(Session caller, String name) {
        return api.post("/customers")
                .as(caller)
                .json(Bodies.with(Bodies.newCustomer(), "name", name))
                .send()
                .expect(201)
                .id();
    }

    public void eraseCustomer(Session owner, UUID customer) {
        api.post("/customers/" + customer + "/erasure")
                .as(owner)
                .json(Bodies.erasure(owner.password()))
                .send()
                .expect(204);
    }

    /** Without a customer. */
    public UUID addVehicle(Session caller) {
        return addVehicle(caller, null);
    }

    public UUID addVehicle(Session caller, UUID customer) {
        return api.post("/vehicles")
                .as(caller)
                .json(Bodies.with(Bodies.newVehicle(), "customerId", customer))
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

    public UUID addTemplate(Session caller) {
        return api.post("/job-templates")
                .as(caller)
                .json(Bodies.newTemplate())
                .send()
                .expect(201)
                .id();
    }

    /** @return its path */
    public String addMaintenance(Session caller, UUID vehicle, UUID template) {
        String path = "/vehicles/" + vehicle + "/maintenance/" + template;
        api.put(path).as(caller).json(Bodies.maintenance()).send().expect(200);
        return path;
    }

    /**
     * Gives the shop a phone, a street and an email, and has its customers told about these.
     *
     * @param notices such as INSPECTION
     */
    public void tellCustomersAbout(Session owner, String... notices) {
        int version = api.get("/shop")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("version")
                .intValue();
        api.put("/shop")
                .as(owner)
                .json(Bodies.with(Bodies.with(Bodies.shopChange(version), "name", "Auto Popescu"), "language", "RO"))
                .send()
                .expect(200);
        int settings = api.get("/shop/settings")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("version")
                .intValue();
        api.put("/shop/settings")
                .as(owner)
                .json(Bodies.with(Bodies.settingsChange(settings), "notices", List.of(notices)))
                .send()
                .expect(200);
    }

    /** Somebody who has agreed to emails, and to nothing else. */
    public UUID addCustomerWithEmail(Session caller, String email) {
        var customer = Bodies.with(Bodies.with(Bodies.newCustomer(), "email", email), "smsConsent", false);
        return api.post("/customers")
                .as(caller)
                .json(customer)
                .send()
                .expect(201)
                .id();
    }

    /** For somebody whose car nobody knows, and with nobody who does it. */
    public UUID addAppointment(Session caller) {
        return api.post("/appointments")
                .as(caller)
                .json(Bodies.newAppointment())
                .send()
                .expect(201)
                .id();
    }

    /** Of the whole shop. */
    public UUID addTimeOff(Session owner) {
        return api.post("/time-off")
                .as(owner)
                .json(Bodies.newTimeOff())
                .send()
                .expect(201)
                .id();
    }

    /** @return the token in the address, for the history of the vehicle */
    public String share(Session caller, UUID vehicle) {
        String url = api.post("/share-links")
                .as(caller)
                .json(Map.of("vehicleId", vehicle))
                .send()
                .expect(201)
                .json()
                .get("url")
                .stringValue();
        return url.substring(url.indexOf('#') + 1);
    }

    /** Of a vehicle, sent by the caller. */
    public UUID addFile(Session caller, UUID vehicle) {
        return api.post("/uploads/attachments?fileName=fata.jpg&vehicleId=" + vehicle)
                .as(caller)
                .file("image/jpeg", TestFiles.jpeg())
                .send()
                .expect(201)
                .id();
    }

    public Session signIn(String email, String password) {
        ApiResponse response = api.post("/auth/login")
                .json(Bodies.signIn(email, password))
                .send()
                .expect(200);
        return session(response.json(), email, password, response.cookie("refresh_token"));
    }

    public Session signInOnMobile(String email, String password) {
        JsonNode body = api.post("/auth/mobile/login")
                .json(Bodies.signIn(email, password))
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
