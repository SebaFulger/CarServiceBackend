package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carservice.support.SharedPostgres;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * What becomes of the rows from a release that knew a customer only as two fields on a vehicle, and a total without lines
 * (ADR 0014).
 */
class UpgradeIT {

    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID OTHER_SHOP = UUID.randomUUID();

    private static JdbcClient database;
    private static List<UUID> vehiclesWithACustomerBefore;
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
        addVehicle(SHOP, "PAPER", null, null, 10, false);
        addWork(SHOP, "PAPER", "2024-03-01", 500, "Frâne față\nși spate, plătit cash", "1980.50");
        addWork(SHOP, "PAPER", "2024-04-01", 600, "x".repeat(300), "0.01");
        addWork(SHOP, "PAPER", "2024-05-01", 700, "În garanție", "0");
        vehiclesWithACustomerBefore = vehiclesWithACustomer("customer_name IS NOT NULL OR customer_phone IS NOT NULL");
        totalsBefore = totals();

        Flyway.configure().dataSource(dataSource).target("19").load().migrate();
        addTimeOff("2026-08-03", "Concediu", false);
        addTimeOff("2026-09-07", "Operație", true);

        Flyway.configure().dataSource(dataSource).load().migrate();
        totalsAfter = totals();
    }

    @Test
    void losesNobodyAndChangesNoTotal() {
        assertThat(vehiclesWithACustomerBefore).hasSize(10);
        assertThat(vehiclesWithACustomer("customer_id IS NOT NULL")).isEqualTo(vehiclesWithACustomerBefore);
        assertThat(totalsBefore).hasSize(27);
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

    @Test
    void makesOneLineOfEachAmountFromTheFirstLineOfTheDescription() {
        assertThat(linesOf("PAPER", "2024-03-01")).containsExactly("0 LABOR Frâne față 1.000 1980.50");
        assertThat(linesOf("PAPER", "2024-04-01")).containsExactly("0 LABOR " + "x".repeat(200) + " 1.000 0.01");
        assertThat(linesOf("PAPER", "2024-05-01")).isEmpty();
        assertThat(database.sql("SELECT DISTINCT status FROM service_records")
                        .query(String.class)
                        .list())
                .containsExactly("DONE");
        assertThat(totalsThatAreNoSum()).isEmpty();
    }

    /** Before V20 it was only marked. */
    @Test
    void forgetsTimeOffThatWasDeletedBefore() {
        assertThat(database.sql("SELECT notes FROM appointments")
                        .query(String.class)
                        .list())
                .containsExactly("Concediu");
    }

    /** Whatever lets people in asks for an active shop, and knows nothing of closed ones. */
    @Test
    void refusesAShopThatIsClosedAndStillActive() {
        assertThatThrownBy(() -> database.sql("UPDATE shops SET closed_at = now() WHERE id = ?")
                        .param(OTHER_SHOP)
                        .update())
                .hasMessageContaining("ck_shops_closed");
    }

    @Test
    void archivesWhoHasOnlyDeletedVehicles() {
        assertThat(customerOf("GONE1")).isEqualTo(customerOf("GONE2"));
        assertThat(describe("GONE1")).isEqualTo("Dan Rus, 0744 777 888, archived");
    }

    /** With two jobs. */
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
        addWork(shop, plate, day, mileageKm, "Schimb ulei", "390.50");
    }

    private static void addWork(UUID shop, String plate, String day, int mileageKm, String description, String total) {
        database.sql("""
                        INSERT INTO service_records (id, shop_id, vehicle_id, mechanic_id, service_date, mileage_km,
                                                     description, total, version, created_at, updated_at)
                        SELECT gen_random_uuid(), shop_id, id, shop_id, ?::date, ?, ?, ?::numeric, 0, now(), now()
                        FROM vehicles WHERE shop_id = ? AND license_plate = ?""")
                .params(day, mileageKm, description, total, shop, plate)
                .update();
    }

    private static void addTimeOff(String day, String notes, boolean deleted) {
        database.sql("""
                        INSERT INTO appointments (id, shop_id, kind, status, starts_at, ends_at, mechanic_id, notes, version, created_at,
                                                  updated_at, deleted_at)
                        SELECT gen_random_uuid(), ?, 'TIME_OFF', 'CONFIRMED', ?::timestamptz, ?::timestamptz + interval '1 day', ?, ?, 0, now(),
                               now(), CASE WHEN ? THEN now() END""").params(SHOP, day, day, SHOP, notes, deleted).update();
    }

    private static List<String> linesOf(String plate, String day) {
        return database.sql("""
                        SELECT concat_ws(' ', position, kind, line.description, quantity, unit_price)
                        FROM work_lines line JOIN service_records work ON work.id = service_record_id
                             JOIN vehicles v ON v.id = vehicle_id
                        WHERE license_plate = ? AND service_date = ?::date ORDER BY position""").params(plate, day).query(String.class).list();
    }

    private static List<UUID> totalsThatAreNoSum() {
        return database.sql("""
                        SELECT id FROM service_records work WHERE total <> (
                            SELECT coalesce(sum(line_total), 0) FROM work_lines WHERE service_record_id = work.id)""").query(UUID.class).list();
    }

    private static int mileageOf(String plate) {
        return database.sql("SELECT mileage_km FROM vehicles WHERE license_plate = ? AND shop_id = ?")
                .params(plate, SHOP)
                .query(Integer.class)
                .single();
    }

    private static List<UUID> vehiclesWithACustomer(String condition) {
        return database.sql("SELECT id FROM vehicles WHERE " + condition + " ORDER BY id")
                .query(UUID.class)
                .list();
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
