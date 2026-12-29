package com.carservice.auth;

import com.carservice.common.time.SqlTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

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
                               (id, email, shop_name, full_name, password_hash, language, created_at, expires_at)
                        VALUES (:id, :email, :shopName, :fullName, :passwordHash, :language, :now, :expiresAt)""")
                .param("id", registration.id())
                .param("email", registration.email())
                .param("shopName", registration.shopName())
                .param("fullName", registration.fullName())
                .param("passwordHash", registration.passwordHash())
                .param("language", registration.language().name())
                .param("now", SqlTime.utc(now))
                .param("expiresAt", SqlTime.utc(now.plus(LIFETIME)))
                .update();
    }

    Optional<Registration> find(UUID id) {
        return jdbc.sql("""
                        SELECT id, email, shop_name, full_name, password_hash, language
                          FROM registrations WHERE id = :id""").param("id", id).query(Registration.class).optional();
    }

    /** From now on only this link works for the address: earlier ones go, whichever person asked for them. */
    @Transactional
    void giveLink(Registration registration, String tokenHash) {
        jdbc.sql("""
                        DELETE FROM registrations
                         WHERE email = :email
                           AND created_at < (SELECT created_at FROM registrations WHERE id = :id)""")
                .param("email", registration.email())
                .param("id", registration.id())
                .update();
        jdbc.sql("UPDATE registrations SET token_hash = :hash, expires_at = :expiresAt WHERE id = :id")
                .param("hash", tokenHash)
                .param("expiresAt", SqlTime.utc(clock.instant().plus(LIFETIME)))
                .param("id", registration.id())
                .update();
    }

    /** Of two clicks at the same moment, only one gets it. */
    Optional<Registration> take(String tokenHash) {
        return jdbc.sql("""
                        DELETE FROM registrations WHERE token_hash = :hash AND expires_at > :now
                        RETURNING id, email, shop_name, full_name, password_hash, language""")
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
