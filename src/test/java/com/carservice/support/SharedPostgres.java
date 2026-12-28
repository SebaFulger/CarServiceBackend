package com.carservice.support;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The PostgreSQL server that all integration tests of a run share. Testcontainers removes it afterwards. */
public final class SharedPostgres {

    static final PostgreSQLContainer SERVER = new PostgreSQLContainer("postgres:16-alpine");

    static {
        SERVER.start();
    }

    private SharedPostgres() {}

    /** A database of its own, for a test that changes the schema. */
    public static DriverManagerDataSource createDatabase(String name) {
        server().sql("CREATE DATABASE " + name).update();
        String url = SERVER.getJdbcUrl().replace("/" + SERVER.getDatabaseName(), "/" + name);
        return new DriverManagerDataSource(url, SERVER.getUsername(), SERVER.getPassword());
    }

    /** Also cuts the connections it still has. */
    public static void dropDatabase(String name) {
        server().sql("DROP DATABASE " + name + " WITH (FORCE)").update();
    }

    private static JdbcClient server() {
        return JdbcClient.create(
                new DriverManagerDataSource(SERVER.getJdbcUrl(), SERVER.getUsername(), SERVER.getPassword()));
    }
}
