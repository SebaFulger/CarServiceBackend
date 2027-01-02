package com.carservice.support;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** A valid body for every request that has one, optional fields included. A test changes only what it is about. */
public final class Bodies {

    private static final AtomicInteger CARS = new AtomicInteger();
    private static final AtomicInteger PHONES = new AtomicInteger();

    private Bodies() {}

    /** An address that no account has. */
    public static String newEmail() {
        return "new-" + UUID.randomUUID() + "@shop.test";
    }

    /** A mobile number that no other customer has. */
    public static String newPhone() {
        return "0711%06d".formatted(PHONES.incrementAndGet());
    }

    public static Map<String, Object> registration(String email) {
        return new HashMap<>(Map.of("email", email, "language", "RO"));
    }

    /** Sent from the page behind the link. */
    public static Map<String, Object> newShop(String token) {
        return new HashMap<>(Map.of(
                "token",
                token,
                "shopName",
                "Atelier Nord",
                "fullName",
                "Ștefan Moldovan",
                "password",
                TestShops.PASSWORD,
                "language",
                "RO"));
    }

    /** For everything that only needs the token from an email. */
    public static Map<String, Object> link(String token) {
        return new HashMap<>(Map.of("token", token));
    }

    public static Map<String, Object> newShareLink(UUID vehicle) {
        return new HashMap<>(Map.of("vehicleId", vehicle, "expiresInDays", 7));
    }

    public static Map<String, Object> passwordReset(String token) {
        return new HashMap<>(Map.of("token", token, "newPassword", "alta-cheie-dinamometrica"));
    }

    public static Map<String, Object> emailChange(String newEmail, String password) {
        return new HashMap<>(Map.of("newEmail", newEmail, "currentPassword", password));
    }

    /** @param password of the account whose email changes */
    public static Map<String, Object> emailConfirmation(String token, String password) {
        return new HashMap<>(Map.of("token", token, "password", password));
    }

    public static Map<String, Object> invitation(String email) {
        return new HashMap<>(Map.of("email", email, "role", "MECHANIC"));
    }

    public static Map<String, Object> acceptance(String token) {
        return new HashMap<>(Map.of("token", token, "fullName", "Ioana Rusu", "password", TestShops.PASSWORD));
    }

    public static Map<String, Object> ownChange(int version) {
        return new HashMap<>(Map.of("fullName", "Ștefan Moldovan-Pop", "version", version));
    }

    public static Map<String, Object> signIn(String email, String password) {
        return new HashMap<>(Map.of("email", email, "password", password));
    }

    public static Map<String, Object> refresh(String refreshToken) {
        return new HashMap<>(Map.of("refreshToken", refreshToken));
    }

    public static Map<String, Object> accountDeletion(String password) {
        return Map.of("currentPassword", password);
    }

    /** @param platform IOS or ANDROID */
    public static Map<String, Object> pushDevice(String platform, String token) {
        return Map.of("platform", platform, "token", token);
    }

    public static Map<String, Object> passwordChange(String current, String next) {
        return new HashMap<>(Map.of("currentPassword", current, "newPassword", next));
    }

    public static Map<String, Object> colleagueChange(int version) {
        return new HashMap<>(
                Map.of("fullName", "Ioana Rusu-Pop", "role", "MECHANIC", "active", true, "version", version));
    }

    /** @param password of the owner who closes it */
    public static Map<String, Object> closure(String password) {
        return new HashMap<>(Map.of("currentPassword", password));
    }

    /** @param password of the owner who erases a customer */
    public static Map<String, Object> erasure(String password) {
        return new HashMap<>(Map.of("currentPassword", password));
    }

    public static Map<String, Object> shopChange(int version) {
        return new HashMap<>(Map.ofEntries(
                Map.entry("name", "Atelier Nord Plus"),
                Map.entry("taxId", "RO12345678"),
                Map.entry("phone", "0700 000 100"),
                Map.entry("email", "atelier@nord.test"),
                Map.entry("website", "https://nord.test/service"),
                Map.entry("address", "Strada Fabricii 12"),
                Map.entry("city", "Cluj-Napoca"),
                Map.entry("currency", "RON"),
                Map.entry("language", "EN"),
                Map.entry("labourRate", new BigDecimal("180.50")),
                Map.entry("reportFooter", "Garanție 12 luni"),
                Map.entry("version", version)));
    }

    public static Map<String, Object> newCustomer() {
        return new HashMap<>(Map.of(
                "name", "Ana Pop",
                "phone", "0700 000 102",
                "email", "ana.pop@client.test",
                "address", "Strada Horea 5, Cluj-Napoca",
                "notes", "Sună după ora 16",
                "preferredChannel", "SMS",
                "smsConsent", true,
                "emailConsent", true,
                "marketingConsent", false));
    }

    public static Map<String, Object> customerChange(int version) {
        return with(with(newCustomer(), "name", "Ana Popescu"), "version", version);
    }

    public static Map<String, Object> vinCheck(String vin) {
        return new HashMap<>(Map.of("vin", vin));
    }

    /** @param mode TRANSFER or CORRECTION */
    public static Map<String, Object> ownerChange(UUID customer, String mode, int version) {
        return new HashMap<>(Map.of("customerId", customer, "mode", mode, "version", version));
    }

    /**
     * With a plate and a VIN that no other body has, and without a customer, who has to exist. The mileage is the one
     * of {@link #newWork}, so that work leaves the vehicle and its version as they are.
     */
    public static Map<String, Object> newVehicle() {
        int number = CARS.incrementAndGet();
        return new HashMap<>(Map.ofEntries(
                Map.entry("licensePlate", "CJ " + number + " TST"),
                Map.entry("vin", "UU1KSD0A658%06d".formatted(number)),
                Map.entry("brand", "Dacia"),
                Map.entry("model", "Logan"),
                Map.entry("year", 2018),
                Map.entry("engine", "1.5 dCi 90 CP"),
                Map.entry("fuel", "DIESEL"),
                Map.entry("colour", "gri"),
                Map.entry("mileageKm", 125_000),
                Map.entry("notes", "Cheia de rezervă e la noi"),
                Map.entry("inspectionExpiresOn", "2027-05-14"),
                Map.entry("insuranceExpiresOn", "2027-01-31"),
                Map.entry("roadTaxExpiresOn", "2027-03-01")));
    }

    public static Map<String, Object> vehicleChange(int version) {
        return with(newVehicle(), "version", version);
    }

    /** Adds up to 1980.50. */
    public static Map<String, Object> newWork(UUID vehicle, UUID mechanic) {
        return new HashMap<>(Map.of(
                "vehicleId",
                vehicle,
                "mechanicId",
                mechanic,
                "serviceDate",
                "2026-01-15",
                "mileageKm",
                125_000,
                "description",
                "Înlocuit distribuția",
                "status",
                "DONE",
                "warrantyNote",
                "12 luni la piese",
                "lines",
                List.of(
                        line("LABOR", "Manoperă distribuție", "4.5", "180"),
                        line("PART", "Kit distribuție", "1", "1170.50"))));
    }

    /** Adds up to 2230.00. */
    public static Map<String, Object> workChange(UUID mechanic, int version) {
        return new HashMap<>(Map.of(
                "mechanicId",
                mechanic,
                "serviceDate",
                "2026-01-16",
                "mileageKm",
                125_010,
                "description",
                "Înlocuit distribuția și pompa de apă",
                "status",
                "DONE",
                "warrantyNote",
                "12 luni la piese",
                "lines",
                List.of(
                        line("LABOR", "Manoperă distribuție", "4.5", "180"),
                        line("PART", "Kit distribuție", "1", "1170.50"),
                        line("PART", "Pompă de apă", "1", "249.50")),
                "version",
                version));
    }

    public static Map<String, Object> line(String kind, String description, String quantity, String unitPrice) {
        return Map.of(
                "kind",
                kind,
                "description",
                description,
                "quantity",
                new BigDecimal(quantity),
                "unitPrice",
                new BigDecimal(unitPrice));
    }

    /** The name is one that no other body has. */
    public static Map<String, Object> newTemplate() {
        return new HashMap<>(Map.of(
                "name",
                "Schimb ulei " + UUID.randomUUID(),
                "description",
                "Schimb de ulei și filtru",
                "warrantyNote",
                "6 luni la manoperă",
                "lines",
                List.of(
                        Map.of(
                                "kind",
                                "LABOR",
                                "description",
                                "Manoperă schimb ulei",
                                "quantity",
                                new BigDecimal("0.5")),
                        line("PART", "Ulei 5W-30", "4.3", "48.90")),
                "maintenance",
                Map.of("intervalKm", 10_000, "intervalMonths", 12)));
    }

    /** Every 15000 km or 12 months, and last done in another shop. */
    public static Map<String, Object> maintenance() {
        return new HashMap<>(
                Map.of("intervalKm", 15_000, "intervalMonths", 12, "doneOn", "2026-01-10", "doneKm", 120_000));
    }

    /**
     * In a month, asked for by somebody whose car nobody knows. Without a mechanic, who has to exist. Nobody is busy with it, so
     * a test can have any number of them.
     */
    public static Map<String, Object> newAppointment() {
        return new HashMap<>(Map.of(
                "day",
                LocalDate.now().plusDays(30).toString(),
                "startTime",
                "10:00",
                "endTime",
                "11:00",
                "status",
                "REQUESTED",
                "contactName",
                "Ion Popescu",
                "contactPhone",
                "0700 000 103",
                "notes",
                "Zgomot la frânare"));
    }

    public static Map<String, Object> appointmentChange(int version) {
        return with(with(newAppointment(), "startTime", "10:30"), "version", version);
    }

    /** Two days in a month, for the whole shop. */
    public static Map<String, Object> newTimeOff() {
        return new HashMap<>(Map.of(
                "fromDay",
                LocalDate.now().plusDays(30).toString(),
                "toDay",
                LocalDate.now().plusDays(31).toString(),
                "notes",
                "Concediu"));
    }

    public static Map<String, Object> settingsChange(int version) {
        return new HashMap<>(Map.of(
                "openingHours",
                List.of(
                        Map.of("weekday", "SATURDAY", "opens", "09:00", "closes", "13:00"),
                        Map.of("weekday", "MONDAY", "opens", "08:30", "closes", "18:00")),
                "notices",
                List.of(),
                "version",
                version));
    }

    public static Map<String, Object> templateChange(int version) {
        return with(newTemplate(), "version", version);
    }

    public static Map<String, Object> with(Map<String, Object> body, String field, Object value) {
        Map<String, Object> changed = new HashMap<>(body);
        changed.put(field, value);
        return changed;
    }
}
