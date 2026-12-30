package com.carservice.erasure;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.audit.AuditHistory;
import com.carservice.audit.AuditSubject;
import com.carservice.common.time.SqlTime;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import com.carservice.tenancy.TenantScope;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Asks the queries directly, with logs that would take hours to write through the API. */
@IntegrationTest
class GiverRepositoryIT {

    private static final int LARGE = 150_000;
    private static final long FEW_BYTES = 5_000_000;

    /** One entry of the log. */
    private record Change(
            UUID vehicle, @Nullable UUID from, @Nullable UUID to, Instant at) {}

    @Autowired
    private TestShops shops;

    @Autowired
    private GiverRepository givers;

    @Autowired
    private AuditHistory history;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private Instant since;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        since = Instant.now().minus(Duration.ofDays(30)).truncatedTo(ChronoUnit.MICROS);
    }

    /** A few customers pass a few vehicles on, back and to nobody. The rule in Java, on the whole list, has to agree. */
    @RepeatedTest(5)
    void agreesWithTheRuleOnAnyLog() {
        var random = new Random();
        List<UUID> customers = Stream.generate(() -> shops.addCustomer(owner, "Ana Pop"))
                .limit(6)
                .toList();
        List<Change> log = new ArrayList<>();
        for (int car = 0; car < 8; car++) {
            UUID vehicle = shops.addVehicle(owner);
            UUID has = null;
            // The first ones are from before the 30 days.
            Instant at = since.minus(Duration.ofDays(3));
            for (int i = random.nextInt(7); i >= 0; i--) {
                UUID next = random.nextInt(5) == 0 ? null : customers.get(random.nextInt(customers.size()));
                if (!Objects.equals(has, next)) {
                    log.add(new Change(vehicle, has, next, at));
                    has = next;
                }
                at = at.plus(Duration.ofMinutes(1 + random.nextInt(3 * 24 * 60)));
            }
            jdbc.sql("UPDATE vehicles SET customer_id = :customer, deleted_at = CASE WHEN :deleted THEN now() END"
                            + " WHERE id = :id")
                    .param("customer", has)
                    .param("deleted", random.nextBoolean())
                    .param("id", vehicle)
                    .update();
        }
        log.forEach(this::write);

        for (UUID customer : customers) {
            List<Instant> gifts = giftsTo(customer, log);
            assertThat(inShop(() -> givers.findLastGifts(customer, since, Limit.of(100))))
                    .as("%s in %s", customer, log)
                    .isEqualTo(gifts);
            assertThat(inShop(() -> givers.findLastGifts(customer, since, Limit.of(2))))
                    .isEqualTo(gifts.stream().limit(2).toList());
            assertThat(inShop(() -> givers.countGiversTo(customer, since)))
                    .as("%s in %s", customer, log)
                    .isEqualTo(gifts.size());
        }
    }

    /** The ids are random, so nobody ever asks for the customer of another shop. If they did, there is nothing. */
    @Test
    void readsOnlyTheLogOfTheShop() {
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID car = shops.addVehicle(owner, ana);
        write(new Change(car, null, ana, since.plusSeconds(1)));
        UUID stranger = shops.registerOwner().shopId();

        assertThat(inShop(() -> givers.countGiversTo(ana, since))).isOne();
        assertThat(inShop(() -> givers.findLastGifts(ana, since, Limit.of(5)))).hasSize(1);
        assertThat(TenantScope.inShop(stranger, () -> givers.countGiversTo(ana, since)))
                .isZero();
        assertThat(TenantScope.inShop(stranger, () -> givers.findLastGifts(ana, since, Limit.of(5))))
                .isEmpty();
    }

    /** All shops share the memory. As lists, these entries took some hundred megabytes. */
    @Test
    void readsALargeLogWithoutLoadingIt() {
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        UUID car = shops.addVehicle(owner, ana);
        jdbc.sql("""
                        INSERT INTO audit_log (id, shop_id, occurred_at, actor_kind, user_id, action, subject_type,
                                               subject, changes)
                        SELECT gen_random_uuid(), :shop, CAST(:since AS timestamptz) + n * interval '10 seconds', 'USER',
                               :user, kind.action, kind.subject_type, kind.subject, kind.changes
                          FROM generate_series(1, :entries) AS n
                         CROSS JOIN LATERAL (VALUES
                               ('CUSTOMER_CHANGED', 'VEHICLE', CAST(:car AS uuid), jsonb_build_array(jsonb_build_object(
                                   'field', 'customerId',
                                   'before', CASE WHEN n % 2 = 0 THEN :dan ELSE :ana END,
                                   'after', CASE WHEN n % 2 = 0 THEN :ana ELSE :dan END))),
                               ('UPDATED', 'USER', CAST(:user AS uuid), jsonb_build_array(jsonb_build_object(
                                   'field', 'role', 'before', 'OWNER', 'after', 'MECHANIC'))))
                               AS kind (action, subject_type, subject, changes)""")
                .param("shop", owner.shopId())
                .param("since", SqlTime.utc(since))
                .param("user", owner.userId())
                .param("entries", LARGE)
                .param("car", car)
                .param("ana", ana.toString())
                .param("dan", dan.toString())
                .update();

        assertThat(withFewBytes(() -> givers.findLastGifts(ana, since, Limit.of(5))))
                .containsExactly(since.plusSeconds(10L * LARGE));
        assertThat(withFewBytes(() -> givers.countGiversTo(ana, since))).isOne();
        assertThat(withFewBytes(() -> history.findThoseThatLost(AuditSubject.USER, "role", "OWNER", since)))
                .containsExactly(owner.userId());
    }

    private <T> T withFewBytes(Supplier<T> question) {
        var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = memory.getCurrentThreadAllocatedBytes();
        T answer = inShop(question);
        assertThat(memory.getCurrentThreadAllocatedBytes() - before).isLessThan(FEW_BYTES);
        return answer;
    }

    private <T> T inShop(Supplier<T> question) {
        return TenantScope.inShop(owner.shopId(), question);
    }

    private void write(Change change) {
        jdbc.sql("""
                        INSERT INTO audit_log (id, shop_id, occurred_at, actor_kind, user_id, action, subject_type,
                                               subject, changes)
                        VALUES (gen_random_uuid(), :shop, :at, 'USER', :user, 'CUSTOMER_CORRECTED', 'VEHICLE', :vehicle,
                                jsonb_build_array(jsonb_strip_nulls(jsonb_build_object(
                                    'field', 'customerId', 'before', CAST(:from AS text), 'after', CAST(:to AS text)))))""")
                .param("shop", owner.shopId())
                .param("at", SqlTime.utc(change.at()))
                .param("user", owner.userId())
                .param("vehicle", change.vehicle())
                .param("from", Objects.toString(change.from(), null))
                .param("to", Objects.toString(change.to(), null))
                .update();
    }

    /** What an erasure counts, as the plan says it, on a list in the order in which it happened. */
    private List<Instant> giftsTo(UUID customer, List<Change> log) {
        Map<UUID, Instant> gifts = new HashMap<>();
        for (Change change : log) {
            boolean theirs = log.stream()
                    .filter(other -> other.vehicle().equals(change.vehicle()))
                    .max(Comparator.comparing(Change::at))
                    .filter(last -> customer.equals(last.to()))
                    .isPresent();
            if (theirs && change.at().isAfter(since) && !customer.equals(change.from())) {
                UUID giver = Objects.requireNonNullElse(change.from(), change.vehicle());
                gifts.merge(giver, change.at(), (one, other) -> one.isAfter(other) ? one : other);
            }
        }
        return gifts.values().stream().sorted(Comparator.reverseOrder()).toList();
    }
}
