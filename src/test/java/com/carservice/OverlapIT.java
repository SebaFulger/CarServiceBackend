package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Two people working on the same thing at the same moment. Mostly in both orders, which {@link RowQueue} decides. */
@IntegrationTest
class OverlapIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private RowQueue queue;

    @Autowired
    private ShopRows rows;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"shops", "users", "customers", "vehicles", "service_records", "job_templates", "appointments"})
    void savesOnlyTheFirstOfTwoEditsOfOneVersion(String table) {
        Target target = target(table);

        List<ApiResponse> answers = queue.at(table, target.id(), List.of(() -> edit(target), () -> edit(target)));

        assertThat(answers.getFirst().expect(200).json().get("version").intValue())
                .isEqualTo(1);
        answers.getLast().expectError(409, "STALE_VERSION");
    }

    @ParameterizedTest
    @CsvSource({
        "users, true",
        "users, false",
        "vehicles, true",
        "vehicles, false",
        "service_records, true",
        "service_records, false",
        "job_templates, true",
        "job_templates, false"
    })
    void keepsWhatIsDeletedDeletedWhenItIsEditedMeanwhile(String table, boolean deletionFirst) {
        Target target = target(table);
        Supplier<ApiResponse> delete = () -> delete(target).expect(204);
        Supplier<ApiResponse> edit = () -> edit(target);

        List<ApiResponse> answers =
                queue.at(table, target.id(), deletionFirst ? List.of(delete, edit) : List.of(edit, delete));

        // They overlap, so an edit that gets through late may still say that it came first.
        ApiResponse edited =
                deletionFirst ? answers.getLast() : answers.getFirst().expect(200);
        assertThat(edited.status()).as(edited.text()).isIn(200, 404, 409);
        assertGone(target);
    }

    /** The deletion of a car reaches the work that someone has open in another window. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deletesTheWorkOfACarWhileItIsEdited(boolean deletionFirst) {
        Target work = target("service_records");
        UUID car = jdbc.sql("SELECT vehicle_id FROM service_records WHERE id = ?")
                .param(work.id())
                .query(UUID.class)
                .single();
        Supplier<ApiResponse> deleteCar =
                () -> api.delete("/vehicles/" + car).as(owner).send().expect(204);
        Supplier<ApiResponse> edit = () -> edit(work);

        List<ApiResponse> answers = queue.at(
                "service_records", work.id(), deletionFirst ? List.of(deleteCar, edit) : List.of(edit, deleteCar));

        assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).isIn(200, 204, 404, 409));
        assertGone(work);
    }

    /** The work is written but not yet visible when the deletion of the car looks for the work to delete. */
    @Test
    void leavesNoWorkOnACarThatIsDeletedWhileTheWorkIsAdded() {
        UUID car = shops.addVehicle(owner);
        Supplier<ApiResponse> addWork = () -> api.post("/service-records")
                .as(owner)
                .json(Bodies.newWork(car, owner.userId()))
                .send();
        Supplier<ApiResponse> deleteCar =
                () -> api.delete("/vehicles/" + car).as(owner).send();

        // The database checks the mechanic after it has written the work, so this row stops it halfway.
        List<ApiResponse> answers = queue.at("users", owner.userId(), List.of(addWork, deleteCar));

        answers.getFirst().expect(201);
        answers.getLast().expect(204);
        assertThat(jdbc.sql("SELECT count(*) FROM service_records WHERE vehicle_id = ? AND deleted_at IS NULL")
                        .param(car)
                        .query(Long.class)
                        .single())
                .isZero();
    }

    /** Each job sees the one before it, so the vehicle ends with the mileage of the newest, or the lower one is refused. */
    @ParameterizedTest
    @CsvSource({
        "2026-01-15, 126000, 2026-01-15, 126500, 201, 126500",
        "2026-01-15, 126500, 2026-01-15, 126000, 409, 126500",
        "2026-01-15, 126000, 2026-01-16, 126500, 201, 126500",
        "2026-01-16, 126500, 2026-01-15, 126000, 201, 126500",
        "2026-01-15, 126500, 2026-01-16, 126000, 409, 126500",
        "2026-01-16, 126000, 2026-01-15, 126500, 409, 126000"
    })
    void keepsTheMileageInOrderWhenTwoJobsAreSavedAtOnce(
            String firstDay, int first, String secondDay, int second, int secondAnswer, int mileage) {
        UUID car = shops.addVehicle(owner);

        List<ApiResponse> answers = queue.at(
                "vehicles", car, List.of(() -> addWork(car, firstDay, first), () -> addWork(car, secondDay, second)));

        answers.getFirst().expect(201);
        if (secondAnswer == 409) {
            answers.getLast().expectError(409, "MILEAGE_CONFLICT", "mileageKm OUT_OF_ORDER");
        } else {
            answers.getLast().expect(201);
        }
        assertThat(api.get("/vehicles/" + car)
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("mileageKm")
                        .intValue())
                .isEqualTo(mileage);
    }

    /** The work must name one of the two owners, the one who had the car when the work was saved. */
    @ParameterizedTest
    @CsvSource({
        "TRANSFER, true, Ana Pop",
        "TRANSFER, false, Dan Rus",
        "CORRECTION, true, Dan Rus",
        "CORRECTION, false, Dan Rus"
    })
    void namesOneOwnerOnWorkThatIsSavedWhileTheCarChangesHands(String mode, boolean workFirst, String named) {
        UUID car = shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop"));
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        Supplier<ApiResponse> addWork = () -> api.post("/service-records")
                .as(owner)
                .json(Bodies.newWork(car, owner.userId()))
                .send()
                .expect(201);
        Supplier<ApiResponse> handOver = () -> handOver(car, dan, mode).expect(200);

        queue.at("vehicles", car, workFirst ? List.of(addWork, handOver) : List.of(handOver, addWork));

        assertThat(customerOfTheWorkOn(car)).isEqualTo(named);
    }

    /** Someone has the job open while the car is put on the right customer. Saving must not bring the wrong one back. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void keepsACorrectedCustomerOnWorkThatIsEditedMeanwhile(boolean editFirst) {
        UUID car = shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop"));
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        UUID work = shops.addWork(owner, car);
        // The same mileage, so that the version of the car stays as it is.
        Map<String, Object> change = Bodies.with(Bodies.workChange(owner.userId(), 0), "mileageKm", 125_000);
        Supplier<ApiResponse> edit = () -> api.put("/service-records/" + work)
                .as(owner)
                .json(change)
                .send()
                .expect(200);
        Supplier<ApiResponse> correct = () -> handOver(car, dan, "CORRECTION").expect(200);

        queue.at("service_records", work, editFirst ? List.of(edit, correct) : List.of(correct, edit));

        assertThat(customerOfTheWorkOn(car)).isEqualTo("Dan Rus");
    }

    /** Whichever comes first, a mechanic never changes who an invoice is for. */
    @ParameterizedTest
    @CsvSource({"true, 403, Ana Pop", "false, 200, Dan Rus"})
    void keepsTheCustomerOfAnInvoiceThatIsWrittenMeanwhile(boolean invoiceFirst, int correction, String named) {
        Session mechanic = shops.addColleague(owner, "MECHANIC");
        UUID car = shops.addVehicle(owner, shops.addCustomer(owner, "Ana Pop"));
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        UUID work = shops.addWork(owner, car);
        Map<String, Object> invoice = Bodies.with(Bodies.workChange(owner.userId(), 0), "status", "INVOICED");
        // The same mileage, so that the version of the car stays as it is.
        invoice.put("mileageKm", 125_000);
        Supplier<ApiResponse> writeInvoice = () -> api.put("/service-records/" + work)
                .as(owner)
                .json(invoice)
                .send()
                .expect(200);
        Supplier<ApiResponse> correct = () -> api.put("/vehicles/" + car + "/customer")
                .as(mechanic)
                .json(Bodies.ownerChange(dan, "CORRECTION", 0))
                .send()
                .expect(correction);

        queue.at("vehicles", car, invoiceFirst ? List.of(writeInvoice, correct) : List.of(correct, writeInvoice));

        assertThat(customerOfTheWorkOn(car)).isEqualTo(named);
    }

    /** Demoting is in UserIT. An owner can also be shut out, or removed. */
    @ParameterizedTest
    @CsvSource({"demote, remove", "remove, deactivate", "deactivate, remove"})
    void keepsOneOwnerWhenTwoTakeEachOtherOut(String first, String second) {
        Session other = shops.addColleague(owner, "OWNER");

        List<ApiResponse> answers = queue.at(
                "shops",
                owner.shopId(),
                List.of(() -> takeOut(first, owner, other), () -> takeOut(second, other, owner)));

        assertThat(answers.getFirst().status()).isIn(200, 204);
        answers.getLast().expectError(409, "LAST_OWNER");
        api.get("/users").as(owner).send().expect(200);
    }

    @Test
    void givesAVinToOnlyOneOfFourAtOnce() {
        List<ApiResponse> answers = Race.of(
                4,
                () -> api.post("/vehicles")
                        .as(owner)
                        .json(Bodies.with(Bodies.newVehicle(), "vin", "WVWZZZ1KZAW000123"))
                        .send());

        assertThat(answers).filteredOn(answer -> answer.status() == 201).hasSize(1);
        assertThat(answers)
                .filteredOn(answer -> answer.status() != 201)
                .allSatisfy(answer -> answer.expectError(409, "VIN_TAKEN", "vin TAKEN"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a registration", "a new password", "a new email", "an invitation"})
    void letsOnlyOneOfFourClicksUseALink(String what) {
        String email = Bodies.newEmail();
        Supplier<ApiResponse> click = switch (what) {
            case "a registration" -> {
                String token = shops.askForShop(email);
                yield () -> api.post("/auth/register/confirm")
                        .json(Bodies.newShop(token))
                        .send();
            }
            case "a new password" -> {
                String token = shops.askForNewPassword(owner.email());
                yield () -> api.post("/auth/password-reset/confirm")
                        .json(Bodies.passwordReset(token))
                        .send();
            }
            case "a new email" -> {
                String token = shops.askForNewEmail(owner, email);
                yield () -> api.post("/auth/email-change/confirm")
                        .json(Bodies.emailConfirmation(token, owner.password()))
                        .send();
            }
            case "an invitation" -> {
                String token = shops.invite(owner, email, "MECHANIC");
                yield () -> api.post("/auth/invitations/accept")
                        .json(Bodies.acceptance(token))
                        .send();
            }
            default -> throw new IllegalArgumentException(what);
        };

        List<ApiResponse> answers = Race.of(4, click);

        assertThat(answers).filteredOn(answer -> answer.status() == 204).hasSize(1);
        assertThat(answers)
                .filteredOn(answer -> answer.status() != 204)
                .allSatisfy(answer -> answer.expectError(404, "LINK_NOT_VALID"));
    }

    /** Every link for an address works, until one of them has made the account. */
    @Test
    void makesOneShopOutOfTwoLinksForOneAddress() {
        String email = Bodies.newEmail();
        List<String> tokens = List.of(shops.askForShop(email), shops.askForShop(email));
        long empty = shopsWithoutAnyone();

        List<ApiResponse> answers = Race.between(
                () -> api.post("/auth/register/confirm")
                        .json(Bodies.newShop(tokens.getFirst()))
                        .send(),
                () -> api.post("/auth/register/confirm")
                        .json(Bodies.newShop(tokens.getLast()))
                        .send());

        assertThat(answers).filteredOn(answer -> answer.status() == 204).hasSize(1);
        assertThat(answers)
                .filteredOn(answer -> answer.status() != 204)
                .allSatisfy(answer -> answer.expectError(404, "LINK_NOT_VALID"));
        assertThat(shopsWithoutAnyone()).isEqualTo(empty);
        shops.signIn(email, TestShops.PASSWORD);
    }

    /** Someone is invited by two shops and registers one of their own, and clicks on all three links at once. */
    @Test
    void givesAnAddressToTheFirstClick() {
        String email = Bodies.newEmail();
        String here = shops.invite(owner, email, "MECHANIC");
        String elsewhere = shops.invite(shops.registerOwner(), email, "MECHANIC");
        String ownShop = shops.askForShop(email);
        long empty = shopsWithoutAnyone();

        List<ApiResponse> answers = Race.between(
                () -> api.post("/auth/invitations/accept")
                        .json(Bodies.acceptance(here))
                        .send(),
                () -> api.post("/auth/invitations/accept")
                        .json(Bodies.acceptance(elsewhere))
                        .send(),
                () -> api.post("/auth/register/confirm")
                        .json(Bodies.newShop(ownShop))
                        .send());

        assertThat(answers).filteredOn(answer -> answer.status() == 204).hasSize(1);
        for (ApiResponse invitation : answers.subList(0, 2)) {
            if (invitation.status() != 204) {
                invitation.expectError(409, "EMAIL_TAKEN", "email TAKEN");
            }
        }
        ApiResponse registration = answers.getLast();
        if (registration.status() != 204) {
            registration.expectError(404, "LINK_NOT_VALID");
        }
        assertThat(shopsWithoutAnyone()).isEqualTo(empty);
    }

    @Test
    void keepsOneInvitationOfThreeForOneAddress() {
        String email = Bodies.newEmail();

        List<ApiResponse> answers = Race.of(
                3,
                () -> api.post("/invitations")
                        .as(owner)
                        .json(Bodies.invitation(email))
                        .send());

        assertThat(answers).allSatisfy(answer -> answer.expect(201));
        assertThat(api.get("/invitations").as(owner).send().expect(200).items("email"))
                .containsExactly(email);
    }

    /** The invitation is replaced while the person accepts the one before. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void doesNotInviteSomeoneWhoIsJoiningAtThisMoment(boolean acceptanceFirst) {
        String email = Bodies.newEmail();
        String token = shops.invite(owner, email, "MECHANIC");
        UUID invitation = jdbc.sql("SELECT id FROM invitations WHERE email = ?")
                .param(email)
                .query(UUID.class)
                .single();
        Supplier<ApiResponse> accept = () -> api.post("/auth/invitations/accept")
                .json(Bodies.acceptance(token))
                .send();
        Supplier<ApiResponse> invite = () -> api.post("/invitations")
                .as(owner)
                .json(Bodies.invitation(email))
                .send();

        List<ApiResponse> answers = queue.at(
                "invitations", invitation, acceptanceFirst ? List.of(accept, invite) : List.of(invite, accept));

        if (acceptanceFirst) {
            answers.getFirst().expect(204);
            answers.getLast().expectError(409, "EMAIL_TAKEN", "email TAKEN");
        } else {
            answers.getFirst().expect(201);
            answers.getLast().expectError(404, "LINK_NOT_VALID");
        }
    }

    /** Whoever comes second sees what the first has done, so no invitation outlives the rights of its sender. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void leavesNoInvitationOfAnOwnerWhoIsTakenOutMeanwhile(boolean invitationFirst) {
        Session leaving = shops.addColleague(owner, "OWNER");
        Supplier<ApiResponse> invite = () -> api.post("/invitations")
                .as(leaving)
                .json(Bodies.invitation(Bodies.newEmail()))
                .send();
        Supplier<ApiResponse> demote = () -> takeOut("demote", owner, leaving).expect(200);

        List<ApiResponse> answers =
                queue.at("shops", owner.shopId(), invitationFirst ? List.of(invite, demote) : List.of(demote, invite));

        if (invitationFirst) {
            answers.getFirst().expect(201);
        } else {
            answers.getLast().expectError(403, "FORBIDDEN");
        }
        assertThat(api.get("/invitations").as(owner).send().expect(200).items("id"))
                .isEmpty();
    }

    /** The first job and another currency, in both orders: the amount must never end up in a currency it was not in. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void keepsTheCurrencyOfTheFirstAmount(boolean amountFirst) {
        UUID car = shops.addVehicle(owner);
        Supplier<ApiResponse> addWork = () -> api.post("/service-records")
                .as(owner)
                .json(Bodies.newWork(car, owner.userId()))
                .send();
        Supplier<ApiResponse> change = () -> api.put("/shop")
                .as(owner)
                .json(Bodies.with(Bodies.shopChange(0), "currency", "EUR"))
                .send();

        List<ApiResponse> answers =
                queue.at("shops", owner.shopId(), amountFirst ? List.of(addWork, change) : List.of(change, addWork));

        if (amountFirst) {
            answers.getFirst().expect(201);
            answers.getLast().expectError(409, "CURRENCY_LOCKED");
        } else {
            answers.getFirst().expect(200);
            answers.getLast().expect(201);
        }
    }

    @Test
    void refusesAnEditThatTakesThePlateOrTheVinOfAnotherCar() {
        Map<String, Object> first = Bodies.newVehicle();
        api.post("/vehicles").as(owner).json(first).send().expect(201);
        String second = "/vehicles/" + shops.addVehicle(owner);
        List<String> before = rows.of(owner.shopId());

        for (String field : List.of("licensePlate", "vin")) {
            api.put(second)
                    .as(owner)
                    .json(Bodies.with(Bodies.vehicleChange(0), field, first.get(field)))
                    .send()
                    .expectError(409, field.equals("vin") ? "VIN_TAKEN" : "LICENSE_PLATE_TAKEN", field + " TAKEN");
        }

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    /** Something two people can have open. It is new, so its version is 0. */
    private record Target(String table, UUID id, String path, Map<String, Object> change) {}

    private Target target(String table) {
        return switch (table) {
            case "shops" -> new Target(table, owner.shopId(), "/shop", Bodies.shopChange(0));
            case "users" -> {
                UUID colleague = shops.addColleague(owner, "MECHANIC").userId();
                yield new Target(table, colleague, "/users/" + colleague, Bodies.colleagueChange(0));
            }
            case "customers" -> {
                UUID customer = shops.addCustomer(owner, "Ana Pop");
                yield new Target(table, customer, "/customers/" + customer, Bodies.customerChange(0));
            }
            case "vehicles" -> {
                UUID vehicle = shops.addVehicle(owner);
                yield new Target(table, vehicle, "/vehicles/" + vehicle, Bodies.vehicleChange(0));
            }
            case "service_records" -> {
                UUID work = shops.addWork(owner, shops.addVehicle(owner));
                yield new Target(table, work, "/service-records/" + work, Bodies.workChange(owner.userId(), 0));
            }
            case "appointments" -> {
                UUID visit = shops.addAppointment(owner);
                yield new Target(table, visit, "/appointments/" + visit, Bodies.appointmentChange(0));
            }
            case "job_templates" -> {
                UUID template = shops.addTemplate(owner);
                yield new Target(table, template, "/job-templates/" + template, Bodies.templateChange(0));
            }
            default -> throw new IllegalArgumentException(table);
        };
    }

    private long shopsWithoutAnyone() {
        return jdbc.sql("SELECT count(*) FROM shops s WHERE NOT EXISTS (SELECT FROM users WHERE shop_id = s.id)")
                .query(Long.class)
                .single();
    }

    private ApiResponse edit(Target target) {
        return api.put(target.path()).as(owner).json(target.change()).send();
    }

    private ApiResponse delete(Target target) {
        return api.delete(target.path()).as(owner).send();
    }

    private ApiResponse handOver(UUID car, UUID customer, String mode) {
        return api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(Bodies.ownerChange(customer, mode, 0))
                .send();
    }

    private ApiResponse addWork(UUID car, String day, int mileageKm) {
        Map<String, Object> work = Bodies.with(Bodies.newWork(car, owner.userId()), "serviceDate", day);
        return api.post("/service-records")
                .as(owner)
                .json(Bodies.with(work, "mileageKm", mileageKm))
                .send();
    }

    private String customerOfTheWorkOn(UUID car) {
        return api.get("/service-records?vehicleId=" + car)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items")
                .get(0)
                .get("customer")
                .get("name")
                .stringValue();
    }

    private void assertGone(Target target) {
        api.get(target.path()).as(owner).send().expect(404);
        assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL FROM " + target.table() + " WHERE id = ?")
                        .param(target.id())
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    private ApiResponse takeOut(String how, Session by, Session whom) {
        String path = "/users/" + whom.userId();
        Map<String, Object> change = Bodies.with(Bodies.colleagueChange(0), "role", "OWNER");
        return switch (how) {
            case "demote" ->
                api.put(path).as(by).json(Bodies.colleagueChange(0)).send();
            case "deactivate" ->
                api.put(path).as(by).json(Bodies.with(change, "active", false)).send();
            case "remove" -> api.delete(path).as(by).send();
            default -> throw new IllegalArgumentException(how);
        };
    }
}
