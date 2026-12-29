package com.carservice.mail;

import com.carservice.common.Ids;
import com.carservice.common.time.SqlTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The emails that have to be sent (ADR 0012). Belongs to no shop, because a password reset may name an address without an
 * account.
 *
 * <p>Each request writes exactly one row, whatever the address, so nothing about an account shows in the work it takes. A
 * row that was dropped is closed from the beginning and has no attempts.
 */
@Component
public class EmailQueue {

    private static final Duration DAY = Duration.ofDays(1);

    private final JdbcClient jdbc;
    private final MailProperties settings;
    private final Clock clock;

    EmailQueue(JdbcClient jdbc, MailProperties settings, Clock clock) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.clock = clock;
    }

    /** Takes part in the transaction of the change that the email is about. */
    @Transactional
    public void add(EmailKind kind, String recipient, @Nullable UUID shopId, @Nullable UUID reference) {
        // Requests for one address take turns, or a burst of them would count each other as not there yet.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:recipient, 0))")
                .param("recipient", recipient)
                .query()
                .listOfRows();
        Instant now = clock.instant();
        jdbc.sql("""
                        INSERT INTO outgoing_emails (id, kind, recipient, shop_id, reference, created_at, due_at, sent_at)
                        SELECT :id, :kind, :recipient, CAST(:shopId AS uuid), CAST(:reference AS uuid), :now, :now,
                               CASE WHEN count(*) >= :limit THEN CAST(:now AS timestamptz) END
                          FROM outgoing_emails
                         WHERE recipient = :recipient AND created_at > :anHourAgo AND (sent_at IS NULL OR attempts > 0)""")
                .param("id", Ids.next())
                .param("kind", kind.name())
                .param("recipient", recipient)
                .param("shopId", shopId)
                .param("reference", reference)
                .param("now", SqlTime.utc(now))
                .param("anHourAgo", SqlTime.utc(now.minus(Duration.ofHours(1))))
                .param("limit", settings.perHourAndAddress())
                .update();
    }

    /** How long a shop has to wait if it has asked for this many emails of a kind within a day, otherwise empty. */
    public Optional<Duration> waitAfter(int limit, EmailKind kind, UUID shopId) {
        Instant now = clock.instant();
        return jdbc.sql("""
                        SELECT created_at FROM outgoing_emails
                         WHERE shop_id = :shopId AND kind = :kind AND created_at > :aDayAgo
                         ORDER BY created_at DESC LIMIT 1 OFFSET :others""")
                .param("shopId", shopId)
                .param("kind", kind.name())
                .param("aDayAgo", SqlTime.utc(now.minus(DAY)))
                .param("others", limit - 1)
                .query(OffsetDateTime.class)
                .optional()
                .map(asked -> Duration.between(now, asked.toInstant().plus(DAY)));
    }

    /**
     * Takes what is due, and in the same statement makes it due again later: after 5 minutes, then after twice as long
     * each time. So no other instance of the API takes it now, and it is tried again whatever happens to this one.
     */
    List<QueuedEmail> takeDue() {
        return jdbc.sql("""
                        WITH due AS MATERIALIZED (
                            SELECT id FROM outgoing_emails WHERE sent_at IS NULL AND due_at <= :now
                             ORDER BY due_at LIMIT 10 FOR UPDATE SKIP LOCKED)
                        UPDATE outgoing_emails AS e
                           SET attempts = attempts + 1,
                               due_at = CAST(:now AS timestamptz) + interval '5 minutes' * power(2, attempts)
                          FROM due WHERE e.id = due.id
                        RETURNING e.id, kind, recipient, shop_id, reference,
                                  due_at > created_at + interval '1 day' AS last_attempt""")
                .param("now", SqlTime.utc(clock.instant()))
                .query(QueuedEmail.class)
                .list();
    }

    void close(UUID id) {
        jdbc.sql("UPDATE outgoing_emails SET sent_at = :now WHERE id = :id")
                .param("now", SqlTime.utc(clock.instant()))
                .param("id", id)
                .update();
    }

    void giveUp(UUID id) {
        jdbc.sql("DELETE FROM outgoing_emails WHERE id = :id").param("id", id).update();
    }

    /** They stay for a day, because they count towards the limits. */
    void deleteClosed() {
        jdbc.sql("DELETE FROM outgoing_emails WHERE sent_at < :aDayAgo")
                .param("aDayAgo", SqlTime.utc(clock.instant().minus(DAY)))
                .update();
    }
}
