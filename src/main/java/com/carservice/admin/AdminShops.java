package com.carservice.admin;

import com.carservice.common.paging.SortDirection;
import com.carservice.common.search.SearchWords;
import com.carservice.common.time.SqlTime;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * What the platform area reads about shops, all from the view shop_usage, and what it changes to lock one out or let it
 * back in (ADR 0009): the state, closing date, stop of its messages, version and time of change in shops, and the end of its open sessions in
 * user_sessions. Nothing about a customer, a vehicle, a job or a person can come from here.
 */
@Repository
class AdminShops {

    private static final String STATE = """
            CASE WHEN closed_at IS NOT NULL THEN 'CLOSED' ELSE status END""";

    private static final String MATCHING = """
             FROM shop_usage
            WHERE (CAST(:state AS text) IS NULL OR :state = %s)
              AND (CAST(:words AS text[]) IS NULL OR cardinality(CAST(:words AS text[])) > 0
                   AND NOT EXISTS (SELECT FROM unnest(CAST(:words AS text[])) AS word
                                   WHERE strpos(search_key(name), search_key(word)) = 0))""".formatted(STATE);

    /** @param suspended also if it is closed */
    record State(boolean suspended, boolean messagesBlocked, int version) {}

    private final JdbcClient jdbc;
    private final Clock clock;

    AdminShops(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    Page<AdminShopResponse> findAll(
            @Nullable String text,
            @Nullable ShopState state,
            int page,
            int size,
            AdminShopSort sort,
            SortDirection direction) {
        String[] words = text == null ? null : SearchWords.in(text).toArray(String[]::new);
        String wantedState = state == null ? null : state.name();
        List<AdminShopResponse> shops = jdbc.sql("SELECT *" + MATCHING + " ORDER BY " + sort.column() + " " + direction
                        + ", id " + direction + " LIMIT :size OFFSET :offset")
                .param("state", wantedState)
                .param("words", words)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(AdminShops::read)
                .list();
        long total = jdbc.sql("SELECT count(*)" + MATCHING)
                .param("state", wantedState)
                .param("words", words)
                .query(Long.class)
                .single();
        return new PageImpl<>(shops, PageRequest.of(page, size), total);
    }

    Optional<AdminShopResponse> find(UUID id) {
        return jdbc.sql("SELECT * FROM shop_usage WHERE id = :id")
                .param("id", id)
                .query(AdminShops::read)
                .optional();
    }

    /** Sign-ins, a closure and the job that erases closed shops wait for this lock, or this waits for them. */
    Optional<State> findAndLock(UUID id) {
        return jdbc.sql("""
                        SELECT status = 'SUSPENDED' AS suspended, messages_blocked_at IS NOT NULL AS messages_blocked, version
                          FROM shops WHERE id = :id FOR NO KEY UPDATE""").param("id", id).query(State.class).optional();
    }

    void suspend(UUID id) {
        change(id, "SUSPENDED");
        jdbc.sql("UPDATE user_sessions SET revoked_at = :now WHERE shop_id = :id AND revoked_at IS NULL")
                .param("now", SqlTime.utc(clock.instant()))
                .param("id", id)
                .update();
    }

    /** Also opens a closed one. */
    void reactivate(UUID id) {
        change(id, "ACTIVE");
    }

    void blockMessages(UUID id) {
        setMessagesBlocked(id, clock.instant());
    }

    void allowMessages(UUID id) {
        setMessagesBlocked(id, null);
    }

    private void setMessagesBlocked(UUID id, @Nullable Instant since) {
        jdbc.sql("""
                        UPDATE shops SET messages_blocked_at = CAST(:since AS timestamptz), version = version + 1, updated_at = :now
                         WHERE id = :id""")
                .param("since", since == null ? null : SqlTime.utc(since))
                .param("now", SqlTime.utc(clock.instant()))
                .param("id", id)
                .update();
    }

    private void change(UUID id, String status) {
        jdbc.sql("""
                        UPDATE shops SET status = :status, closed_at = NULL, version = version + 1, updated_at = :now
                         WHERE id = :id""")
                .param("status", status)
                .param("now", SqlTime.utc(clock.instant()))
                .param("id", id)
                .update();
    }

    private static AdminShopResponse read(ResultSet row, int number) throws SQLException {
        Instant closedAt = instant(row, "closed_at");
        return new AdminShopResponse(
                row.getObject("id", UUID.class),
                row.getString("name"),
                closedAt == null ? ShopState.valueOf(row.getString("status")) : ShopState.CLOSED,
                instant(row, "created_at"),
                closedAt,
                instant(row, "last_sign_in_at"),
                row.getLong("users"),
                row.getLong("customers"),
                row.getLong("vehicles"),
                row.getLong("service_records"),
                row.getLong("stored_bytes"),
                row.getLong("sms_last_30_days"),
                row.getLong("messages_sent_last_30_days"),
                row.getLong("messages_refused_last_30_days"),
                row.getLong("stops_last_30_days"),
                instant(row, "messages_blocked_at"),
                row.getInt("version"));
    }

    private static @Nullable Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }
}
