package com.carservice.mail;

import com.carservice.common.Ids;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.time.SqlTime;
import com.carservice.mail.EmailKind.Limit;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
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

    private static final Duration HOUR = Duration.ofHours(1);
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
        Instant now = clock.instant();
        boolean dropped = kind.limit() == Limit.BY_ADDRESS && hasEnough(kind, recipient, now);
        jdbc.sql("""
                        INSERT INTO outgoing_emails (id, kind, recipient, shop_id, reference, created_at, due_at, sent_at)
                        VALUES (:id, :kind, :recipient, :shopId, :reference, :now, :now, :sentAt)""")
                .param("id", Ids.next())
                .param("kind", kind.name())
                .param("recipient", recipient)
                .param("shopId", shopId)
                .param("reference", reference)
                .param("now", SqlTime.utc(now))
                .param("sentAt", dropped ? SqlTime.utc(now) : null)
                .update();
    }

    private boolean hasEnough(EmailKind kind, String recipient, Instant now) {
        // Requests for one address take turns, or a burst of them would count each other as not there yet.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:recipient, 0))")
                .param("recipient", recipient)
                .query()
                .listOfRows();
        return jdbc.sql("""
                        SELECT count(*) >= :limit FROM outgoing_emails
                         WHERE recipient = :recipient AND kind = :kind AND created_at > :anHourAgo
                           AND (sent_at IS NULL OR attempts > 0)""")
                .param("limit", settings.perHourAndAddress())
                .param("recipient", recipient)
                .param("kind", kind.name())
                .param("anHourAgo", SqlTime.utc(now.minus(HOUR)))
                .query(Boolean.class)
                .single();
    }

    /**
     * For what a shop or a person asks for. Refuses it before anything has changed, so that the email from before keeps its
     * link. Everyone counts only their own requests, so the refusal tells nothing about others. The caller has locked the
     * shop or the person, or two requests at once would each be the last one.
     *
     * @param person whose id is the reference of the email, or null if the whole shop is counted
     * @param perDay how many of the kind they may ask for
     * @throws ApiException with RATE_LIMITED and the time to wait
     */
    public void requireRoom(EmailKind kind, String recipient, UUID shopId, @Nullable UUID person, int perDay) {
        Stream.of(
                        wait(kind, shopId, person, null, perDay, DAY),
                        wait(kind, shopId, person, recipient, settings.perHourAndAddress(), HOUR))
                .flatMap(Optional::stream)
                .max(Comparator.naturalOrder())
                .ifPresent(wait -> {
                    throw ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, wait);
                });
    }

    /** @param recipient null for all of them */
    private Optional<Duration> wait(
            EmailKind kind,
            UUID shopId,
            @Nullable UUID person,
            @Nullable String recipient,
            int limit,
            Duration period) {
        Instant now = clock.instant();
        return jdbc.sql("""
                        SELECT created_at FROM outgoing_emails
                         WHERE shop_id = :shopId AND kind = :kind AND created_at > :start
                           AND reference = coalesce(:person, reference)
                           AND recipient = coalesce(:recipient, recipient)
                         ORDER BY created_at DESC LIMIT 1 OFFSET :others""")
                .param("shopId", shopId)
                .param("kind", kind.name())
                .param("start", SqlTime.utc(now.minus(period)))
                .param("person", person)
                .param("recipient", recipient)
                .param("others", limit - 1)
                .query(OffsetDateTime.class)
                .optional()
                .map(asked -> Duration.between(now, asked.toInstant().plus(period)));
    }

    /**
     * Part of a change after which the links that were sent to an address no longer work: it gets an account or loses it,
     * or the links of its account are used up. An email may only be dropped while there is another with a link that works,
     * so counting starts anew. Only whoever owns the account can cause that.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void forgetSentTo(String address) {
        List<String> kinds = Arrays.stream(EmailKind.values())
                .filter(kind -> kind.limit() == Limit.BY_ADDRESS)
                .map(EmailKind::name)
                .toList();
        jdbc.sql("DELETE FROM outgoing_emails WHERE recipient = :address AND kind IN (:kinds) AND sent_at IS NOT NULL")
                .param("address", address)
                .param("kinds", kinds)
                .update();
    }

    /**
     * For someone who has deleted their account. Nothing that waits is for them any more, and no row may name them, nor a
     * new address that they had asked for. The addresses they had before are known from the notices of each change.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void forgetPerson(UUID userId, String address) {
        jdbc.sql("""
                        DELETE FROM outgoing_emails
                         WHERE recipient = :address OR reference = :userId
                            OR recipient IN (SELECT recipient FROM outgoing_emails
                                              WHERE reference = :userId AND kind = :changed)""")
                .param("address", address)
                .param("userId", userId)
                .param("changed", EmailKind.EMAIL_CHANGED.name())
                .update();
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
                        RETURNING e.id, kind, recipient, shop_id, reference, created_at,
                                  due_at > created_at + interval '1 day' AS last_attempt""")
                .param("now", SqlTime.utc(clock.instant()))
                .query(QueuedEmail.class)
                .list();
    }

    /**
     * For how long the oldest email waits that has not left, also if it was tried. Without those whose address was refused, or
     * a stranger with one such address would make it look as if the mail server did not work. Asked from outside and not noted
     * by the job, so that it goes on rising if the job stops.
     */
    Duration oldestWaiting() {
        return ageOfOldest("NOT address_refused");
    }

    /**
     * The same for those that were left out, as long as the mail server has taken no email since. If it takes others, the
     * trouble is with the address. If not, it can be a setting of ours, such as a sender that it does not know.
     */
    Duration oldestRefused() {
        return ageOfOldest("""
                address_refused AND NOT EXISTS (SELECT FROM mail_server WHERE accepted_at >= outgoing_emails.created_at)""");
    }

    /** @param which a condition written here and never one that somebody has typed */
    private Duration ageOfOldest(String which) {
        Instant now = clock.instant();
        return jdbc.sql("SELECT created_at FROM outgoing_emails WHERE sent_at IS NULL AND " + which
                        + " ORDER BY created_at LIMIT 1")
                .query(OffsetDateTime.class)
                .optional()
                .map(asked -> Duration.between(asked.toInstant(), now))
                .orElse(Duration.ZERO);
    }

    /** The mail server has taken it. */
    void closeSent(UUID id) {
        jdbc.sql("""
                        WITH taken AS (UPDATE mail_server SET accepted_at = :now)
                        UPDATE outgoing_emails SET sent_at = :now WHERE id = :id""").param("now", SqlTime.utc(clock.instant())).param("id", id).update();
    }

    /** It is tried again. Whatever happens to it then, others say better whether the mail server works. */
    void noteRefusedAddress(UUID id) {
        jdbc.sql("UPDATE outgoing_emails SET address_refused = true WHERE id = :id")
                .param("id", id)
                .update();
    }

    /** Without having sent it. */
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
