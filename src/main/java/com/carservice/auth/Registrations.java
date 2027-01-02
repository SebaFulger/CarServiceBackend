package com.carservice.auth;

import com.carservice.common.time.SqlTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Registrations that wait for the click on their link. They belong to no shop, because there is none yet. */
@Component
class Registrations {

    /** The email says so too. */
    private static final Duration LIFETIME = Duration.ofHours(48);

    private final JdbcClient jdbc;
    private final Clock clock;

    Registrations(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    void add(Registration registration) {
        Instant now = clock.instant();
        jdbc.sql("""
                        INSERT INTO registrations
                               (id, email, language, created_at, expires_at)
                        VALUES (:id, :email, :language, :now, :expiresAt)""")
                .param("id", registration.id())
                .param("email", registration.email())
                .param("language", registration.language().name())
                .param("now", SqlTime.utc(now))
                .param("expiresAt", SqlTime.utc(now.plus(LIFETIME)))
                .update();
    }

    Optional<Registration> find(UUID id) {
        return jdbc.sql("SELECT id, email, language FROM registrations WHERE id = :id")
                .param("id", id)
                .query(Registration.class)
                .optional();
    }

    /** Leaves earlier links for the address alone: a stranger could make them worthless by asking again. */
    void giveLink(UUID id, String tokenHash) {
        jdbc.sql("UPDATE registrations SET token_hash = :hash, expires_at = :expiresAt WHERE id = :id")
                .param("hash", tokenHash)
                .param("expiresAt", SqlTime.utc(clock.instant().plus(LIFETIME)))
                .param("id", id)
                .update();
    }

    Optional<Registration> findOpen(String tokenHash) {
        return jdbc.sql("SELECT id, email, language FROM registrations WHERE token_hash = :hash AND expires_at > :now")
                .param("hash", tokenHash)
                .param("now", SqlTime.utc(clock.instant()))
                .query(Registration.class)
                .optional();
    }

    /** Of two clicks at the same moment, only one gets it. */
    Optional<Registration> take(String tokenHash) {
        return jdbc.sql("""
                        DELETE FROM registrations WHERE token_hash = :hash AND expires_at > :now
                        RETURNING id, email, language""")
                .param("hash", tokenHash)
                .param("now", SqlTime.utc(clock.instant()))
                .query(Registration.class)
                .optional();
    }

    int deleteExpired() {
        return jdbc.sql("DELETE FROM registrations WHERE expires_at <= :now")
                .param("now", SqlTime.utc(clock.instant()))
                .update();
    }
}
