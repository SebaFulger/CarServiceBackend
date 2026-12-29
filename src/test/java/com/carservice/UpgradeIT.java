package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.SharedPostgres;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * What becomes of the rows from before (ADR 0014), and how the release before this one gets along with the new schema.
 * It knows a customer only as two fields on a vehicle. Its statements are written out here.
 */
class UpgradeIT {

    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID OTHER_SHOP = UUID.randomUUID();

    private static JdbcClient database;
    private static List<String> totalsBefore;
    private static List<String> totalsAfter;

    @BeforeAll
    static void migrateAShopFromBefore() {
        var dataSource = SharedPostgres.createDatabase("upgrade");
        database = JdbcClient.create(dataSource);
        Flyway.configure().dataSource(dataSource).target("4").load().migrate();
        for (UUID shop : List.of(SHOP, OTHER_SHOP)) {
            database.sql("""
                            INSERT INTO shops (id, name, currency, time_zone, status, version, created_at, updated_at)
                            VALUES (?, 'Atelier', 'RON', 'Europe/Bucharest', 'ACTIVE', 0, now(), now())""").param(shop).update();
            database.sql("""
                            INSERT INTO users (id, shop_id, email, full_name, password_hash, role, active, version,
                                               created_at, updated_at)
                            VALUES (?, ?, ? || '@shop.test', 'Vlad', 'x', 'OWNER', true, 0, now(), now())""").params(shop, shop, shop.toString()).update();
        }
        addVehicle(SHOP, "SAME1", "ana pop", "0744123456", 30, false);
        addVehicle(SHOP, "SAME2", "Ana  Pop", "+40 744 123 456", 20, false);
        addVehicle(SHOP, "SAME3", "Ána Pop", "0040744-123-456", 10, true);
        addVehicle(SHOP, "PHONE2", "Ana Pop", "0744999888", 10, false);
        addVehicle(SHOP, "NAME1", "Ion Popescu", null, 10, false);
        addVehicle(SHOP, "NAME2", "Ion Popescu", null, 10, false);
        addVehicle(SHOP, "NUMBER", null, "0744 555 666", 10, false);
        addVehicle(SHOP, "NOBODY", null, null, 10, false);
        addVehicle(SHOP, "GONE1", "Dan Rus", "0744777888", 10, true);
        addVehicle(SHOP, "GONE2", "Dan Rus", "0744 777 888", 5, true);
        addVehicle(OTHER_SHOP, "SAME1", "Ana Pop", "0744123456", 10, false);
        totalsBefore = totals();

        Flyway.configure().dataSource(dataSource).load().migrate();
        totalsAfter = totals();
    }

    @Test
    void losesNobodyAndChangesNoTotal() {
        assertThat(database.sql("""
                                SELECT license_plate FROM vehicles
                                WHERE (customer_id IS NULL) <> (customer_name IS NULL AND customer_phone IS NULL)""").query(String.class).list()).isEmpty();
        assertThat(totalsBefore).hasSize(22);
        assertThat(totalsAfter).isEqualTo(totalsBefore);
        assertThat(database.sql("""
                                SELECT count(*) FROM service_records work JOIN vehicles v ON v.id = work.vehicle_id
                                WHERE work.customer_id IS DISTINCT FROM v.customer_id""").query(Long.class).single()).isZero();
    }

    @Test
    void makesOneCustomerOfEachNameAndPhoneInAShop() {
        assertThat(customerOf("SAME1")).isEqualTo(customerOf("SAME2")).isEqualTo(customerOf("SAME3"));
        assertThat(customerOf("PHONE2")).isNotEqualTo(customerOf("SAME1"));
        assertThat(database.sql("SELECT customer_id FROM vehicles WHERE shop_id = ?")
                        .param(OTHER_SHOP)
                        .query(UUID.class)
                        .single())
                .isNotEqualTo(customerOf("SAME1"));
    }

    @Test
    void takesTheSpellingOfTheNewestVehicleThatIsStillThere() {
        assertThat(describe("SAME1")).isEqualTo("Ana  Pop, +40 744 123 456, in use");
    }

    @Test
    void takesANameWithoutAPhoneForSomeoneElseEachTime() {
        assertThat(describe("NAME1")).isEqualTo("Ion Popescu, -, in use").isEqualTo(describe("NAME2"));
        assertThat(customerOf("NAME1")).isNotEqualTo(customerOf("NAME2"));
    }

    @Test
    void namesACustomerWithoutANameByThePhone() {
        assertThat(describe("NUMBER")).isEqualTo("0744 555 666, 0744 555 666, in use");
    }

    @Test
    void takesTheMileageOfTheNewestJob() {
        assertThat(mileageOf("SAME1")).isEqualTo(3000);
        assertThat(mileageOf("GONE1")).isEqualTo(3000);
    }

    /** The release before knows no mileage of a vehicle, only that of its work. */
    @Test
    void followsTheWorkThatTheReleaseBeforeSaves() {
        addVehicle(SHOP, "DRIVEN", null, null, 0, false);
        addWork(SHOP, "DRIVEN", "2026-02-01", 5000);
        addWork(SHOP, "DRIVEN", "2025-02-01", 9000);
        assertThat(mileageOf("DRIVEN")).isEqualTo(5000);

        database.sql("UPDATE vehicles SET mileage_km = 6000 WHERE license_plate = 'DRIVEN'")
                .update();
        database.sql("""
                        UPDATE service_records SET mileage_km = mileage_km, service_date = service_date, version = 1
                        WHERE mileage_km = 5000""").update();
        assertThat(mileageOf("DRIVEN")).isEqualTo(6000);

        database.sql("""
                        UPDATE service_records SET mileage_km = 6500, service_date = service_date
                        WHERE mileage_km = 5000""").update();
        assertThat(mileageOf("DRIVEN")).isEqualTo(6500);
    }

    @Test
    void archivesWhoHasOnlyDeletedVehicles() {
        assertThat(customerOf("GONE1")).isEqualTo(customerOf("GONE2"));
        assertThat(describe("GONE1")).isEqualTo("Dan Rus, 0744 777 888, archived");
    }

    @Test
    void findsTheCustomerWhomTheReleaseBeforeNamesByNameAndPhone() {
        addVehicle(SHOP, "OLD1", "ANA POP", "0744.123.456", 0, false);
        addVehicle(SHOP, "OLD2", "Maria Neagu", "0744111222", 0, false);
        addVehicle(SHOP, "OLD3", null, null, 0, false);

        assertThat(customerOf("OLD1")).isEqualTo(customerOf("SAME1"));
        assertThat(describe("OLD2")).isEqualTo("Maria Neagu, 0744111222, in use");
        assertThat(database.sql("SELECT count(*) FROM vehicles WHERE license_plate = 'OLD3' AND customer_id IS NULL")
                        .query(Long.class)
                        .single())
                .isOne();
        assertThat(database.sql("""
                                SELECT count(*) FROM service_records work JOIN vehicles v ON v.id = work.vehicle_id
                                WHERE v.license_plate = 'OLD2' AND work.customer_id = v.customer_id""").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void givesAVehicleToSomeoneElseWhenTheReleaseBeforeTypesAnotherName() {
        addVehicle(SHOP, "SOLD", "Vechi Proprietar", "0744000001", 0, false);
        UUID before = customerOf("SOLD");

        saveInTheReleaseBefore("SOLD", "Nou Proprietar", "0744000002");

        assertThat(describe("SOLD")).isEqualTo("Nou Proprietar, 0744000002, in use");
        assertThat(database.sql("""
                                SELECT DISTINCT work.customer_id FROM service_records work JOIN vehicles v ON v.id = vehicle_id
                                WHERE license_plate = 'SOLD'""").query(UUID.class).single()).isEqualTo(before);

        saveInTheReleaseBefore("SOLD", null, null);

        assertThat(database.sql("SELECT count(customer_id) FROM vehicles WHERE license_plate = 'SOLD'")
                        .query(Long.class)
                        .single())
                .isZero();
    }

    /** Without a phone there is nothing to find them by, so the copies on the vehicle have to follow the name. */
    @Test
    void keepsOneCustomerWithoutAPhoneAfterTheyAreRenamed() {
        addVehicle(SHOP, "RENAME", "Gheorghe", null, 0, false);
        UUID customer = customerOf("RENAME");

        database.sql("UPDATE customers SET name = 'Gheorghe Lup' WHERE id = ?")
                .param(customer)
                .update();
        saveInTheReleaseBefore("RENAME", "Gheorghe Lup", null);

        assertThat(customerOf("RENAME")).isEqualTo(customer);
        assertThat(database.sql("SELECT customer_name FROM vehicles WHERE license_plate = 'RENAME'")
                        .query(String.class)
                        .single())
                .isEqualTo("Gheorghe Lup");
        assertThat(database.sql("SELECT count(*) FROM customers WHERE name LIKE 'Gheorghe%'")
                        .query(Long.class)
                        .single())
                .isOne();
    }

    @Test
    void showsTheReleaseBeforeWhoOwnsAVehicleNow() {
        addVehicle(SHOP, "GIVEN", "Vechi Proprietar", "0744000001", 0, false);

        database.sql("UPDATE vehicles SET customer_id = ? WHERE license_plate = 'GIVEN'")
                .param(customerOf("NAME1"))
                .update();

        assertThat(database.sql("SELECT customer_name FROM vehicles WHERE license_plate = 'GIVEN'")
                        .query(String.class)
                        .single())
                .isEqualTo("Ion Popescu");
        assertThat(database.sql("SELECT count(customer_phone) FROM vehicles WHERE license_plate = 'GIVEN'")
                        .query(Long.class)
                        .single())
                .isZero();
    }

    /** With two jobs. This is how the release before stores both, before the migration and after it. */
    private static void addVehicle(
            UUID shop, String plate, String customerName, String customerPhone, int daysOld, boolean deleted) {
        UUID vehicle = UUID.randomUUID();
        database.sql("""
                        INSERT INTO vehicles (id, shop_id, license_plate, brand, model, customer_name, customer_phone,
                                              version, created_at, updated_at, deleted_at)
                        SELECT ?, ?, ?, 'Dacia', 'Logan', ?, ?, 0, day, day, CASE WHEN ? THEN now() END
                        FROM (SELECT now() - make_interval(days => ?) AS day) AS created""")
                .params(vehicle, shop, plate, customerName, customerPhone, deleted, daysOld)
                .update();
        addWork(shop, plate, "2026-01-15", 3000);
        addWork(shop, plate, "2025-01-15", 1000);
    }

    private static void addWork(UUID shop, String plate, String day, int mileageKm) {
        database.sql("""
                        INSERT INTO service_records (id, shop_id, vehicle_id, mechanic_id, service_date, mileage_km,
                                                     description, total, version, created_at, updated_at)
                        SELECT gen_random_uuid(), shop_id, id, shop_id, ?::date, ?, 'Schimb ulei', 390.50, 0, now(), now()
                        FROM vehicles WHERE shop_id = ? AND license_plate = ?""").params(day, mileageKm, shop, plate).update();
    }

    private static int mileageOf(String plate) {
        return database.sql("SELECT mileage_km FROM vehicles WHERE license_plate = ? AND shop_id = ?")
                .params(plate, SHOP)
                .query(Integer.class)
                .single();
    }

    /** Hibernate writes every column that this release knows, changed or not. */
    private static void saveInTheReleaseBefore(String plate, String customerName, String customerPhone) {
        database.sql("""
                        UPDATE vehicles SET license_plate = license_plate, brand = 'Skoda', model = model, year = year,
                                            vin = vin, customer_name = ?, customer_phone = ?, version = version + 1
                        WHERE license_plate = ?""").params(customerName, customerPhone, plate).update();
    }

    private static List<String> totals() {
        return database.sql("SELECT id || ' ' || total FROM service_records ORDER BY id")
                .query(String.class)
                .list();
    }

    private static UUID customerOf(String plate) {
        return database.sql("SELECT customer_id FROM vehicles WHERE license_plate = ? AND shop_id = ?")
                .params(plate, SHOP)
                .query(UUID.class)
                .single();
    }

    private static String describe(String plate) {
        return database.sql("""
                        SELECT name || ', ' || coalesce(phone, '-') || ', '
                               || CASE WHEN archived_at IS NULL THEN 'in use' ELSE 'archived' END
                        FROM customers WHERE id = ?""").param(customerOf(plate)).query(String.class).single();
    }
}
