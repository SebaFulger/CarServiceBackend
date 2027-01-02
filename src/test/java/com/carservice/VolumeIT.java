package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carservice.support.SharedPostgres;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The data of the load test fits the tables of today. It is only run by hand, so without this nobody would notice a migration
 * that breaks it, or a new table that stays empty in it.
 */
class VolumeIT {

    /** What people leave behind in a few days, or only when something goes wrong. The load test makes its own sessions. */
    private static final Set<String> LEFT_EMPTY = Set.of(
            "account_links",
            "erasures",
            "invitations",
            "outgoing_emails",
            "refresh_tokens",
            "request_keys",
            "stored_object_deletions",
            "user_sessions");

    private static JdbcClient database;

    @BeforeAll
    static void loadASmallOne() {
        var dataSource = SharedPostgres.createDatabase("volume");
        Flyway.configure().dataSource(dataSource).load().migrate();
        load("volume");
        database = JdbcClient.create(dataSource);
    }

    @Test
    void givesTheLargeShopATenthOfAllCarsAndJobs() {
        assertThat(count("SELECT count(*) FROM shops")).isEqualTo(5);
        assertThat(count("SELECT count(*) FROM vehicles")).isEqualTo(100);
        assertThat(count("SELECT count(*) FROM service_records")).isEqualTo(1000);
        String ofTheLargeShop = " WHERE shop_id = (SELECT id FROM shops WHERE name = 'Atelier 1')";
        assertThat(count("SELECT count(*) FROM vehicles" + ofTheLargeShop)).isEqualTo(10);
        assertThat(count("SELECT count(*) FROM service_records" + ofTheLargeShop))
                .isEqualTo(100);
    }

    @Test
    void hasTotalsThatTheirLinesAddUpTo() {
        assertThat(count("""
                        SELECT count(*) FROM service_records work WHERE total IS DISTINCT FROM
                            (SELECT sum(line_total) FROM work_lines WHERE service_record_id = work.id)""")).isZero();
    }

    @Test
    void leavesNoTableOfAShopEmptyWithoutAReason() {
        List<String> empty = database.sql("""
                                SELECT table_name FROM information_schema.columns JOIN information_schema.tables USING (table_schema, table_name)
                                 WHERE table_schema = 'public' AND column_name = 'shop_id' AND table_type = 'BASE TABLE'""").query(String.class).list().stream()
                .filter(table -> count("SELECT count(*) FROM " + table) == 0)
                .toList();
        assertThat(empty).containsExactlyInAnyOrderElementsOf(LEFT_EMPTY);
    }

    @Test
    void namesPeopleAndCarsOfEveryShopForTheScript() {
        String people = SharedPostgres.runFile("volume", Path.of("load/people.sql"));
        assertThat(people).contains("p1@s1.load.test", "p50@s1.load.test", "p5@s5.load.test");
    }

    /** Everybody in it has a password that is public. */
    @Test
    void stopsInADatabaseThatSomebodyUses() {
        assertThatThrownBy(() -> load("volume")).hasMessageContaining("This database is in use");
        assertThat(count("SELECT count(*) FROM shops")).isEqualTo(5);

        var dataSource = SharedPostgres.createDatabase("volume_with_an_admin");
        Flyway.configure().dataSource(dataSource).load().migrate();
        var other = JdbcClient.create(dataSource);
        other.sql(
                        "INSERT INTO platform_admins (id, email, password_hash, created_at) VALUES (gen_random_uuid(), 'a@b.test', '-', now())")
                .update();
        assertThatThrownBy(() -> load("volume_with_an_admin")).hasMessageContaining("This database is in use");
        assertThat(other.sql("SELECT count(*) FROM shops").query(Long.class).single())
                .isZero();
    }

    @Test
    void makesNoAdminWithAPublicPassword() {
        assertThat(count("SELECT count(*) FROM platform_admins")).isZero();
    }

    private static void load(String name) {
        SharedPostgres.runFile(name, Path.of("load/volume.sql"), "shops=5", "cars=100");
    }

    private static long count(String question) {
        return database.sql(question).query(Long.class).single();
    }
}
