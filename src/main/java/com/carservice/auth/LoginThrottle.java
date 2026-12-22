package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Stops someone from guessing passwords. Attempts count per email, whether or not it has an account.
 *
 * <p>This is the only native SQL in the application: counting has to be one atomic statement, or parallel guesses
 * would slip past the limit. The table belongs to no shop. Call it outside a transaction, so that a failed sign-in
 * does not roll its own attempt back.
 */
@Component
class LoginThrottle {

    private final JdbcClient jdbc;
    private final LoginThrottleProperties limits;
    private final Clock clock;

    LoginThrottle(JdbcClient jdbc, LoginThrottleProperties limits, Clock clock) {
        this.jdbc = jdbc;
        this.limits = limits;
        this.clock = clock;
    }

    /** Counts the attempt before the password is checked, and refuses it if the email is locked. */
    void countAttempt(String email) {
        String key = Sha256.hex(email);
        Instant now = clock.instant();
        int counted = jdbc.sql("""
                        INSERT INTO login_throttles AS t (email_hash, attempts, resets_at) VALUES (:key, 1, :resetsAt)
                        ON CONFLICT (email_hash) DO UPDATE
                           SET attempts = CASE WHEN t.resets_at <= :now THEN 1 ELSE t.attempts + 1 END,
                               resets_at = excluded.resets_at
                         WHERE t.resets_at <= :now OR t.attempts < :maxAttempts""")
                .param("key", key)
                .param("now", utc(now))
                .param("resetsAt", utc(now.plus(limits.lockDuration())))
                .param("maxAttempts", limits.maxAttempts())
                .update();
        if (counted == 0) {
            throw ApiException.tryAgainAfter(ErrorCode.TOO_MANY_ATTEMPTS, remainingLock(key, now));
        }
    }

    /** For a password that turned out to be right. */
    void clear(String email) {
        jdbc.sql("DELETE FROM login_throttles WHERE email_hash = :key")
                .param("key", Sha256.hex(email))
                .update();
    }

    int deleteExpired() {
        return jdbc.sql("DELETE FROM login_throttles WHERE resets_at <= :now")
                .param("now", utc(clock.instant()))
                .update();
    }

    private Duration remainingLock(String key, Instant now) {
        return jdbc.sql("SELECT resets_at FROM login_throttles WHERE email_hash = :key")
                .param("key", key)
                .query(OffsetDateTime.class)
                .optional()
                .map(resetsAt -> Duration.between(now, resetsAt.toInstant()))
                .orElse(Duration.ZERO);
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
