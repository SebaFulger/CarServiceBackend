package com.carservice;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.SharedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.assertj.core.api.SoftAssertions;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

class SchemaIT {

    private static final String MIGRATIONS = "classpath:db/migration";
    private static final String DEMO = "classpath:db/demo";

    /** The migrations of the release that knew no customers, lines or files. */
    private static final int FIRST_RELEASE = 2;

    private static final MigrationVersion LAST_BEFORE_THE_APPS = MigrationVersion.fromVersion("12");

    private static final Set<String> NEW_TABLES = Set.of(
            "request_keys",
            "push_devices",
            "work_types",
            "maintenance_rules",
            "appointments",
            "opening_hours",
            "shop_settings",
            "customer_messages",
            "feature_changes",
            "mail_server",
            "terms_acceptances");

    /** Each car with its customer and its mileage, and each job with its total, which its lines have to add up to. */
    private static final String CARS = """
            SELECT concat_ws(', ', license_plate, name, customers.phone, mileage_km)
              FROM vehicles LEFT JOIN customers ON customers.id = customer_id ORDER BY license_plate""";

    private static final String WORK = """
            SELECT concat_ws(', ', id, mileage_km, total, (SELECT sum(line_total) FROM work_lines WHERE service_record_id = work.id))
              FROM service_records work ORDER BY id""";

    /** That release has the customer on the car, and no lines. The mileage of a car is the one of its last job. */
    private static final String CARS_IN_THE_FIRST_RELEASE = """
            SELECT concat_ws(', ', license_plate, customer_name, customer_phone,
                             (SELECT mileage_km FROM service_records WHERE vehicle_id = car.id ORDER BY service_date DESC LIMIT 1))
              FROM vehicles car ORDER BY license_plate""";

    private static final String WORK_IN_THE_FIRST_RELEASE =
            "SELECT concat_ws(', ', id, mileage_km, total, total) FROM service_records ORDER BY id";

    /** A rollback that forgets a function or an index stops the next migration. So does one that takes the history. */
    @Test
    void leavesTheSchemaFromBeforeEachMigrationWithItsRollbackAndBuildsTheSameAgain() {
        DataSource database = SharedPostgres.createDatabase("rollback");
        List<MigrationInfo> migrations =
                List.of(configure(database, MIGRATIONS).load().info().all());
        Map<MigrationInfo, List<String>> before = new HashMap<>();
        for (MigrationInfo migration : migrations) {
            before.put(migration, catalogue(database));
            configure(database, MIGRATIONS)
                    .target(migration.getVersion())
                    .load()
                    .migrate();
        }
        List<String> migrated = catalogue(database);

        for (MigrationInfo migration : migrations.reversed()) {
            run("db/rollback/" + migration.getScript(), database);
            assertThat(catalogue(database))
                    .as("after the rollback of %s", migration.getScript())
                    .isEqualTo(before.get(migration));
        }
        assertThat(count(database, "flyway_schema_history")).isZero();

        migrate(database, MIGRATIONS);
        assertThat(migrated).hasSizeGreaterThan(80);
        assertThat(catalogue(database)).isEqualTo(migrated);
    }

    /** On empty tables a script passes that fails, or loses something it should not, as soon as there are rows. */
    @Test
    void keepsNamesPhonesTotalsAndMileagesThroughARollbackToTheFirstRelease() {
        DataSource database = SharedPostgres.createDatabase("rollback_with_data");
        Flyway flyway = migrate(database, MIGRATIONS);
        run("db/demo/R__demo_data.sql", database);
        run("db/rows-the-demo-lacks.sql", database);
        assertThat(tables(database))
                .hasSizeGreaterThan(20)
                .allSatisfy(
                        table -> assertThat(count(database, table)).as(table).isPositive());
        List<String> cars = rows(database, CARS);
        List<String> work = rows(database, WORK);
        assertThat(cars).contains("CJ12STF, Ștefan Țurcan, 0700 000 101, 67104");

        List<MigrationInfo> newestFirst = List.of(flyway.info().applied()).reversed();
        List<MigrationInfo> sinceThen = newestFirst.subList(0, newestFirst.size() - FIRST_RELEASE);
        sinceThen.forEach(migration -> run("db/rollback/" + migration.getScript(), database));
        assertThat(rows(database, CARS_IN_THE_FIRST_RELEASE)).isEqualTo(cars);
        assertThat(rows(database, WORK_IN_THE_FIRST_RELEASE)).isEqualTo(work);

        flyway.migrate();
        assertThat(rows(database, CARS)).isEqualTo(cars);
        assertThat(rows(database, WORK)).isEqualTo(work);
        assertThat(rows(database, "SELECT count(*) FROM shops WHERE status = 'SUSPENDED'"))
                .as("shops that were closed and may not be open now")
                .containsExactly("1");

        newestFirst.forEach(migration -> run("db/rollback/" + migration.getScript(), database));
        assertThat(tables(database)).isEmpty();
    }

    /** Back to the release before the phone apps and forward again, one after the other as an operator does it. */
    @Test
    void keepsEveryRowThroughEachRollbackToTheReleaseBeforeTheApps() {
        DataSource database = SharedPostgres.createDatabase("rollback_of_the_apps");
        Flyway flyway = migrate(database, MIGRATIONS);
        run("db/demo/R__demo_data.sql", database);
        run("db/rows-the-demo-lacks.sql", database);
        List<String> before = everyRow(database);
        assertThat(before).hasSizeGreaterThan(500);

        List.of(flyway.info().applied()).reversed().stream()
                .takeWhile(migration -> migration.getVersion().compareTo(LAST_BEFORE_THE_APPS) > 0)
                .forEach(migration -> {
                    run("db/rollback/" + migration.getScript(), database);
                    assertThat(everyRow(database))
                            .as("after the rollback of %s", migration.getScript())
                            .isEqualTo(before);
                });
        assertThat(rows(database, """
                SELECT license_plate FROM vehicles LEFT JOIN customers c ON c.id = customer_id
                 WHERE (customer_name, customer_phone) IS DISTINCT FROM (c.name, c.phone)"""))
                .as("vehicles without the copy of their customer")
                .isEmpty();

        flyway.migrate();
        assertThat(everyRow(database)).isEqualTo(before);
    }

    @Test
    void keepsDemoDataOutOfTheMigrations() {
        DataSource database = SharedPostgres.createDatabase("no_demo");
        migrate(database, MIGRATIONS);

        assertThat(count(database, "shops")).isZero();
    }

    @Test
    void addsDemoDataOnlyOnce() {
        DataSource database = SharedPostgres.createDatabase("demo");
        migrate(database, MIGRATIONS, DEMO);
        long customers = count(database, "customers");
        long vehicles = count(database, "vehicles");
        long records = count(database, "service_records");
        long lines = count(database, "work_lines");
        long templates = count(database, "job_templates");
        long types = count(database, "work_types");
        long rules = count(database, "maintenance_rules");
        long appointments = count(database, "appointments");
        long messages = count(database, "customer_messages");

        run("db/demo/R__demo_data.sql", database);

        assertThat(count(database, "shops")).isEqualTo(2);
        assertThat(count(database, "users")).isEqualTo(6);
        assertThat(count(database, "customers")).isPositive().isEqualTo(customers);
        assertThat(count(database, "vehicles")).isPositive().isEqualTo(vehicles);
        assertThat(count(database, "service_records")).isPositive().isEqualTo(records);
        assertThat(count(database, "work_lines")).isGreaterThan(2 * records).isEqualTo(lines);
        assertThat(count(database, "job_templates")).isPositive().isEqualTo(templates);
        assertThat(count(database, "work_types")).isGreaterThan(records).isEqualTo(types);
        assertThat(count(database, "maintenance_rules")).isPositive().isEqualTo(rules);
        assertThat(count(database, "appointments")).isPositive().isEqualTo(appointments);
        assertThat(count(database, "customer_messages")).isPositive().isEqualTo(messages);
    }

    @Test
    void keepsTheRowsOfEachShopApart() {
        DataSource database = SharedPostgres.createDatabase("tenant_rules");
        migrate(database, MIGRATIONS);

        SoftAssertions.assertSoftly(schema -> {
            schema.assertThat(tablesWhere(database, """
                    NOT EXISTS (SELECT FROM pg_attribute WHERE attrelid = t.oid AND attname = 'shop_id'
                                AND attnotnull)"""))
                    .as("tables without a required shop_id")
                    .isEmpty();
            schema.assertThat(tablesWhere(database, """
                    NOT EXISTS (SELECT FROM pg_constraint WHERE conrelid = t.oid AND contype = 'u'
                                AND pg_get_constraintdef(oid) = 'UNIQUE (shop_id, id)')"""))
                    .as("tables without UNIQUE (shop_id, id)")
                    .isEmpty();
            schema.assertThat(tablesWhere(database, """
                    EXISTS (SELECT FROM pg_constraint WHERE conrelid = t.oid AND contype = 'f'
                            AND pg_get_constraintdef(oid) NOT LIKE 'FOREIGN KEY (shop_id%')"""))
                    .as("tables with a foreign key that can point into another shop")
                    .isEmpty();
            schema.assertThat(tablesWhere(database, """
                    EXISTS (SELECT FROM pg_attribute a WHERE attrelid = t.oid AND attname LIKE '%\\_id'
                            AND (relname, attname) NOT IN (('customer_messages', 'vehicle_id'), ('customer_messages', 'subject_id'))
                            AND NOT EXISTS (SELECT FROM pg_constraint WHERE conrelid = t.oid AND contype = 'f'
                                            AND a.attnum = ANY (conkey)))"""))
                    // What a message was about may be erased with its new owner, and the message stays with the old
                    // one.
                    .as("tables with an id of something else that no foreign key checks")
                    .isEmpty();
            schema.assertThat(tablesWhere(database, """
                    EXISTS (SELECT FROM pg_attribute WHERE attrelid = t.oid AND attname = 'deleted_at')
                    AND EXISTS (SELECT FROM pg_index WHERE indrelid = t.oid AND indisunique AND NOT indisprimary
                                AND indpred IS NULL AND pg_get_indexdef(indexrelid) NOT LIKE '%(shop_id, id)')"""))
                    .as("tables where a deleted row keeps its unique value taken")
                    .isEmpty();
        });
    }

    /** Without what came after that release, the erasures of people, and what is only a copy of a customer. */
    private static List<String> everyRow(DataSource database) {
        return tables(database).stream()
                .filter(table -> !NEW_TABLES.contains(table))
                .flatMap(table -> rows(database, """
                        SELECT '%1$s ' || (to_jsonb(t) - 'customer_name' - 'customer_phone' - 'search_text' - 'interval_km' - 'interval_months' - 'messages_stopped_at' - 'morning_notice_on' - 'messages_blocked_at' - 'address_refused')::text
                          FROM %1$s t
                         WHERE to_jsonb(t) ->> 'kind' IS DISTINCT FROM 'USER' ORDER BY 1""".formatted(table)).stream())
                .toList();
    }

    /** Every table of the application, except the shops themselves and what belongs to no shop. */
    private static List<String> tablesWhere(DataSource database, String condition) {
        return JdbcClient.create(database)
                .sql("""
                        SELECT relname FROM pg_class t
                        WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace
                          AND relname NOT IN ('shops', 'login_throttles', 'registrations', 'outgoing_emails',
                                              'stored_object_deletions', 'erasures', 'push_devices', 'platform_admins', 'platform_admin_sessions', 'feature_changes', 'mail_server',
                                              'flyway_schema_history')
                          AND\s""" + condition)
                .query(String.class)
                .list();
    }

    private static Flyway migrate(DataSource database, String... locations) {
        Flyway flyway = configure(database, locations).load();
        flyway.migrate();
        return flyway;
    }

    private static FluentConfiguration configure(DataSource database, String... locations) {
        return Flyway.configure().dataSource(database).locations(locations);
    }

    /** As a whole. Split at each semicolon, a function would fall apart. */
    private static void run(String script, DataSource database) {
        try {
            new JdbcTemplate(database).execute(new ClassPathResource(script).getContentAsString(UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * One line for everything a migration can create, except Flyway's own table and the extensions, which may have
     * been there before.
     */
    private static List<String> catalogue(DataSource database) {
        return JdbcClient.create(database).sql("""
                        SELECT line FROM (
                          SELECT 'column ' || attrelid::regclass || '.' || attname || ' '
                                 || format_type(atttypid, atttypmod) || ' ' || attcollation::regcollation || ' '
                                 || attnotnull || ' ' || coalesce(pg_get_expr(adbin, adrelid), '') AS line
                          FROM pg_class t JOIN pg_attribute ON attrelid = t.oid AND attnum > 0 AND NOT attisdropped
                          LEFT JOIN pg_attrdef ON adrelid = attrelid AND adnum = attnum
                          WHERE relkind IN ('r', 'v', 'S') AND relnamespace = 'public'::regnamespace
                          UNION ALL SELECT 'constraint ' || conrelid::regclass || ' ' || conname || ' '
                                 || pg_get_constraintdef(oid)
                          FROM pg_constraint WHERE connamespace = 'public'::regnamespace
                          UNION ALL SELECT 'index ' || indexdef FROM pg_indexes WHERE schemaname = 'public'
                          UNION ALL SELECT 'function ' || pg_get_functiondef(oid)
                          FROM pg_proc f WHERE pronamespace = 'public'::regnamespace
                            AND NOT EXISTS (SELECT FROM pg_depend WHERE objid = f.oid AND deptype = 'e')
                          UNION ALL SELECT 'collation ' || collname
                          FROM pg_collation WHERE collnamespace = 'public'::regnamespace
                          UNION ALL SELECT 'trigger ' || pg_get_triggerdef(oid) FROM pg_trigger WHERE NOT tgisinternal
                        ) found WHERE line NOT LIKE '%flyway_schema_history%' ORDER BY line""").query(String.class).list();
    }

    private static List<String> tables(DataSource database) {
        return rows(database, """
                SELECT relname FROM pg_class WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace
                   AND relname <> 'flyway_schema_history' ORDER BY relname""");
    }

    private static List<String> rows(DataSource database, String query) {
        return JdbcClient.create(database).sql(query).query(String.class).list();
    }

    private static long count(DataSource database, String table) {
        return JdbcClient.create(database)
                .sql("SELECT count(*) FROM " + table)
                .query(Long.class)
                .single();
    }
}
