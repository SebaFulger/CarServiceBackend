package com.carservice.support;

import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Makes platform admins as the script on the server does, and signs them in. */
public final class TestAdmins {

    public static final String PASSWORD = "cheie-fixa-de-platforma";

    private static final int QUICKLY = 4;
    private static final String HASH = "{bcrypt}" + new BCryptPasswordEncoder(QUICKLY).encode(PASSWORD);

    private final ApiClient api;
    private final JdbcClient jdbc;

    TestAdmins(ApiClient api, JdbcClient jdbc) {
        this.api = api;
        this.jdbc = jdbc;
    }

    /** @return the email */
    public String create() {
        String email = "admin-" + UUID.randomUUID() + "@platform.test";
        jdbc.sql("INSERT INTO platform_admins (id, email, password_hash, created_at) VALUES (?, ?, ?, now())")
                .params(UUID.randomUUID(), email, HASH)
                .update();
        return email;
    }

    /** @return the token of a new admin */
    public String signIn() {
        return signIn(create());
    }

    /** @return the token */
    public String signIn(String email) {
        return api.post("/admin/sessions")
                .json(Map.of("email", email, "password", PASSWORD))
                .send()
                .expect(201)
                .json()
                .get("token")
                .stringValue();
    }
}
