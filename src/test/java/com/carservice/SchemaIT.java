package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.SharedPostgres;
import java.util.List;
import javax.sql.DataSource;
import org.assertj.core.api.SoftAssertions;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class SchemaIT {

    private static final String MIGRATIONS = "classpath:db/migration";
    private static final String DEMO = "classpath:db/demo";

    @Test
    void rollsBackEveryMigrationAndAppliesItAgain() {
        DataSource database = SharedPostgres.createDatabase("rollback");
        Flyway flyway = migrate(database, MIGRATIONS);
        List<String> migrated = tables(database);

        for (MigrationInfo migration : List.of(flyway.info().applied()).reversed()) {
            run("db/rollback/" + migration.getScript(), database);
        }
        assertThat(tables(database)).containsExactly("flyway_schema_history");

        flyway.migrate();
        assertThat(tables(database)).isEqualTo(migrated);
    }

    /** Not only the tables: a rollback that forgets a function or an index stops the next migration. */
    @Test
    void leavesNothingBehindAfterARollbackAndBuildsTheSameSchemaAgain() {
        DataSource database = SharedPostgres.createDatabase("rollback_catalogue");
        Flyway flyway = migrate(database, MIGRATIONS);
        List<String> migrated = catalogue(database);

        for (MigrationInfo migration : List.of(flyway.info().applied()).reversed()) {
            run("db/rollback/" + migration.getScript(), database);
        }
        assertThat(catalogue(database)).isEqualTo(catalogue(SharedPostgres.createDatabase("empty")));

        flyway.migrate();
        assertThat(migrated).hasSizeGreaterThan(80);
        assertThat(catalogue(database)).isEqualTo(migrated);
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
        long vehicles = count(database, "vehicles");
        long records = count(database, "service_records");

        run("db/demo/R__demo_data.sql", database);

        assertThat(count(database, "shops")).isEqualTo(2);
        assertThat(count(database, "users")).isEqualTo(6);
        assertThat(count(database, "vehicles")).isPositive().isEqualTo(vehicles);
        assertThat(count(database, "service_records")).isPositive().isEqualTo(records);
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
                            AND NOT EXISTS (SELECT FROM pg_constraint WHERE conrelid = t.oid AND contype = 'f'
                                            AND a.attnum = ANY (conkey)))"""))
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

    /** Every table of the application, except the shops themselves and the counters that belong to no shop. */
    private static List<String> tablesWhere(DataSource database, String condition) {
        return JdbcClient.create(database)
                .sql("""
                        SELECT relname FROM pg_class t
                        WHERE relkind = 'r' AND relnamespace = 'public'::regnamespace
                          AND relname NOT IN ('shops', 'login_throttles', 'flyway_schema_history')
                          AND\s""" + condition)
                .query(String.class)
                .list();
    }

    private static Flyway migrate(DataSource database, String... locations) {
        Flyway flyway =
                Flyway.configure().dataSource(database).locations(locations).load();
        flyway.migrate();
        return flyway;
    }

    private static void run(String script, DataSource database) {
        new ResourceDatabasePopulator(new ClassPathResource(script)).execute(database);
    }

    private static List<String> tables(DataSource database) {
        return JdbcClient.create(database)
                .sql("SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename")
                .query(String.class)
                .list();
    }

    /**
     * One line for everything a migration can create, except Flyway's own table and the unaccent extension, which may
     * have been there before.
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
                          UNION ALL SELECT 'function ' || oid::regprocedure
                          FROM pg_proc f WHERE pronamespace = 'public'::regnamespace
                            AND NOT EXISTS (SELECT FROM pg_depend WHERE objid = f.oid AND deptype = 'e')
                          UNION ALL SELECT 'collation ' || collname
                          FROM pg_collation WHERE collnamespace = 'public'::regnamespace
                          UNION ALL SELECT 'trigger ' || tgname FROM pg_trigger WHERE NOT tgisinternal
                        ) found WHERE line NOT LIKE '%flyway_schema_history%' ORDER BY line""").query(String.class).list();
    }

    private static long count(DataSource database, String table) {
        return JdbcClient.create(database)
                .sql("SELECT count(*) FROM " + table)
                .query(Long.class)
                .single();
    }
}
