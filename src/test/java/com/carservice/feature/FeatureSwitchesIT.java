package com.carservice.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.IntegrationTest;
import com.carservice.support.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The state of a feature and what was done to it, in one table (ADR 0030). */
@IntegrationTest
class FeatureSwitchesIT {

    private static final UUID GONE = UUID.randomUUID();

    @Autowired
    private FeatureSwitches switches;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void forgetEarlierChanges() {
        switches.change(Feature.SMS, true, "Gata", GONE);
        jdbc.sql("DELETE FROM feature_changes").update();
    }

    @AfterEach
    void switchEverythingOnAgain() {
        clock.reset();
        switches.change(Feature.SMS, true, "Gata", GONE);
    }

    @Test
    void isOnUntilSomebodySwitchesItOff() {
        assertThat(switches.list())
                .containsExactly(
                        new FeatureStateResponse(Feature.REGISTRATION, true, List.of()),
                        new FeatureStateResponse(Feature.CUSTOMER_MESSAGES, true, List.of()),
                        new FeatureStateResponse(Feature.SMS, true, List.of()),
                        new FeatureStateResponse(Feature.UPLOADS, true, List.of()),
                        new FeatureStateResponse(Feature.PHONE_NOTIFICATIONS, true, List.of()));
    }

    /** The one that was asked knows it at once, and the other within the ten seconds of the contract. */
    @Test
    void countsOnEveryInstance() {
        var other = new FeatureSwitches(jdbc, clock);
        assertThat(other.isOn(Feature.SMS)).isTrue();
        assertThat(switches.isOn(Feature.SMS)).isTrue();

        switches.change(Feature.SMS, false, "Furnizorul nu răspunde", GONE);

        assertThat(switches.isOn(Feature.SMS)).isFalse();
        assertThat(switches.isOn(Feature.UPLOADS)).isTrue();
        await().atMost(Duration.ofSeconds(10)).until(() -> !other.isOn(Feature.SMS));
    }

    /** Also with a clock that is behind that of the server before. */
    @Test
    void goesByTheLastChangeWhateverTheClockSays() {
        switches.change(Feature.SMS, false, "Oprit", GONE);
        clock.moveTo(Instant.parse("2020-01-01T00:00:00Z"));

        FeatureStateResponse now = switches.change(Feature.SMS, true, "Pornit", GONE);

        assertThat(now.enabled()).isTrue();
        assertThat(now.changes()).extracting(FeatureChangeResponse::reason).containsExactly("Pornit", "Oprit");
        assertThat(now.changes()).extracting(FeatureChangeResponse::changedBy).containsOnlyNulls();
    }

    @Test
    void notesNothingForWhatIsAlreadySo() {
        switches.change(Feature.SMS, false, "Oprit", GONE);

        assertThat(switches.change(Feature.SMS, false, "Încă o dată", GONE).changes())
                .extracting(FeatureChangeResponse::reason)
                .containsExactly("Oprit");
    }

    @Test
    void notesOneOfManyAtTheSameMoment() {
        List<CompletableFuture<FeatureStateResponse>> clicks = IntStream.range(0, 5)
                .mapToObj(i ->
                        CompletableFuture.supplyAsync(() -> switches.change(Feature.SMS, false, "Clic " + i, GONE)))
                .toList();
        clicks.forEach(CompletableFuture::join);

        assertThat(switches.change(Feature.SMS, false, "Încă o dată", GONE).changes())
                .hasSize(1);
    }

    @Test
    void showsTheLastTenChanges() {
        for (int i = 0; i < 12; i++) {
            switches.change(Feature.SMS, i % 2 == 1, "Nr. " + i, GONE);
        }

        List<FeatureChangeResponse> changes =
                switches.change(Feature.SMS, true, "Deja", GONE).changes();
        assertThat(changes).hasSize(10);
        assertThat(changes.getFirst().reason()).isEqualTo("Nr. 11");
        assertThat(changes.getLast().reason()).isEqualTo("Nr. 2");
    }

    /** An older release has to live with the word of a newer one. */
    @Test
    void ignoresAFeatureThatItDoesNotKnow() {
        jdbc.sql("""
                        INSERT INTO feature_changes (id, feature, enabled, reason, admin_id, changed_at)
                        VALUES (gen_random_uuid(), 'FROM_TOMORROW', false, 'x', gen_random_uuid(), now())""").update();

        assertThat(switches.list()).hasSize(5).allMatch(FeatureStateResponse::enabled);
    }
}
