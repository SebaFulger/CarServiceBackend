package com.carservice.feature;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Whether the database answers. Without it nothing here does. */
@Component
class DatabaseCheck {

    private final JdbcClient jdbc;

    DatabaseCheck(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Fails if it does not. */
    void requireAnswer() {
        jdbc.sql("SELECT 1").query(Integer.class).single();
    }
}
