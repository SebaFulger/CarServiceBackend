package com.carservice.feature;

import com.carservice.common.Ids;
import com.carservice.common.time.SqlTime;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * What is switched off (ADR 0030). The table only grows, and the newest row of a feature is its state, so state and trace
 * cannot differ. No row means on. It belongs to no shop.
 */
@Component
public class FeatureSwitches {

    /** So that another instance follows within the ten seconds that the contract promises. */
    private static final long KNOWN_FOR = Duration.ofSeconds(5).toNanos();

    private static final int LAST_CHANGES = 10;

    /** @param askedAt of {@link System#nanoTime} */
    private record Known(boolean enabled, long askedAt) {}

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Map<Feature, Known> known = new ConcurrentHashMap<>();

    FeatureSwitches(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Cheap enough to ask each time. Nobody waits for somebody else who is asking: whoever waits can hold the connection that
     * the other one needs.
     */
    public boolean isOn(Feature feature) {
        Known last = known.get(feature);
        long now = System.nanoTime();
        if (last != null && now - last.askedAt() < KNOWN_FOR) {
            return last.enabled();
        }
        return remember(feature, new Known(read(feature), now));
    }

    /** What was asked last counts, or an answer from before a change could hide it. */
    private boolean remember(Feature feature, Known answer) {
        return known.merge(feature, answer, (one, other) -> one.askedAt() - other.askedAt() > 0 ? one : other)
                .enabled();
    }

    private boolean read(Feature feature) {
        return jdbc.sql("""
                        SELECT enabled FROM feature_changes WHERE feature = :feature
                         ORDER BY changed_at DESC, id DESC LIMIT 1""")
                .param("feature", feature.name())
                .query(Boolean.class)
                .optional()
                .orElse(true);
    }

    @Transactional(readOnly = true)
    public List<FeatureStateResponse> list() {
        return Arrays.stream(Feature.values()).map(this::stateOf).toList();
    }

    /** What is already so stays as it is, and nothing is noted. Two admins take turns, so that the last one counts. */
    @Transactional
    public FeatureStateResponse change(Feature feature, boolean enabled, String reason, UUID adminId) {
        jdbc.sql("LOCK TABLE feature_changes IN SHARE ROW EXCLUSIVE MODE").update();
        if (read(feature) != enabled) {
            note(feature, enabled, reason, adminId);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    remember(feature, new Known(enabled, System.nanoTime()));
                }
            });
        }
        return stateOf(feature);
    }

    /** Always later than the one before, also if the clocks of two servers differ. */
    private void note(Feature feature, boolean enabled, String reason, UUID adminId) {
        jdbc.sql("""
                        INSERT INTO feature_changes (id, feature, enabled, reason, admin_id, changed_at)
                        SELECT :id, :feature, :enabled, :reason, :adminId,
                               greatest(CAST(:now AS timestamptz), max(changed_at) + interval '1 microsecond')
                          FROM feature_changes WHERE feature = :feature""")
                .param("id", Ids.next())
                .param("feature", feature.name())
                .param("enabled", enabled)
                .param("reason", reason)
                .param("adminId", adminId)
                .param("now", SqlTime.utc(clock.instant()))
                .update();
    }

    private FeatureStateResponse stateOf(Feature feature) {
        List<FeatureChangeResponse> changes = jdbc.sql("""
                        SELECT enabled, reason, changed_at, email
                          FROM feature_changes LEFT JOIN platform_admins ON platform_admins.id = admin_id
                         WHERE feature = :feature
                         ORDER BY changed_at DESC, feature_changes.id DESC LIMIT :most""")
                .param("feature", feature.name())
                .param("most", LAST_CHANGES)
                .query(FeatureSwitches::readChange)
                .list();
        return new FeatureStateResponse(
                feature, changes.isEmpty() || changes.getFirst().enabled(), changes);
    }

    private static FeatureChangeResponse readChange(ResultSet row, int number) throws SQLException {
        return new FeatureChangeResponse(
                row.getBoolean("enabled"),
                row.getString("reason"),
                row.getObject("changed_at", OffsetDateTime.class).toInstant(),
                row.getString("email"));
    }
}
