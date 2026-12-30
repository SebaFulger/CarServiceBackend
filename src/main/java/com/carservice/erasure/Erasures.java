package com.carservice.erasure;

import com.carservice.common.time.SqlTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Deletes for good, inside the database, because Hibernate would turn each deletion into a soft one (ADR 0011). The one
 * class with native SQL on the tables of shops: it returns ids and nothing else, and the shop is in every condition.
 *
 * <p>The database remembers what it has erased, so that this can be repeated when a restore has brought it back.
 */
@Component
class Erasures {

    /** An erased customer who is in the database again. */
    record ReturnedCustomer(UUID shopId, UUID id) {}

    private static final Duration DAY = Duration.ofDays(1);

    private final JdbcClient jdbc;
    private final Clock clock;

    Erasures(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** With their vehicles and all that belongs to those. Does nothing if the shop has no such customer. */
    void eraseCustomer(UUID shopId, UUID customerId) {
        jdbc.sql("SELECT erase_customer(:shopId, :customerId, :now)")
                .param("shopId", shopId)
                .param("customerId", customerId)
                .param("now", SqlTime.utc(clock.instant()))
                .query()
                .listOfRows();
    }

    /**
     * The caller has locked the shop. What a restore made necessary again counts with the day of the first time.
     *
     * @return empty if the shop has erased fewer than the given number of customers in the last 24 hours
     */
    Optional<Duration> waitForNextCustomer(UUID shopId, int perDay) {
        Instant now = clock.instant();
        return jdbc.sql("""
                        SELECT erased_at FROM erasures
                         WHERE shop_id = :shopId AND kind = 'CUSTOMER' AND erased_at > :aDayAgo
                         ORDER BY erased_at DESC LIMIT 1 OFFSET :others""")
                .param("shopId", shopId)
                .param("aDayAgo", SqlTime.utc(now.minus(DAY)))
                .param("others", perDay - 1)
                .query(OffsetDateTime.class)
                .optional()
                .map(erasedAt -> Duration.between(now, erasedAt.toInstant().plus(DAY)));
    }

    /** @return false if it is not time yet, or if somebody else was faster or has opened the shop again */
    boolean purgeShop(UUID shopId) {
        return jdbc.sql("SELECT purge_shop(:shopId, :now)")
                .param("shopId", shopId)
                .param("now", SqlTime.utc(clock.instant()))
                .query(Boolean.class)
                .single();
    }

    /** Those whose time is over, and those that were erased before. {@link #purgeShop} looks again, under a lock. */
    List<UUID> findShopsToPurge() {
        return jdbc.sql("""
                        SELECT id FROM shops
                         WHERE closed_at <= CAST(:now AS timestamptz) - interval '30 days'
                            OR id IN (SELECT subject FROM erasures WHERE kind = 'SHOP')
                         ORDER BY closed_at""")
                .param("now", SqlTime.utc(clock.instant()))
                .query(UUID.class)
                .list();
    }

    List<ReturnedCustomer> findReturnedCustomers() {
        return jdbc.sql("""
                        SELECT c.shop_id, c.id FROM erasures e
                          JOIN customers c ON c.shop_id = e.shop_id AND c.id = e.subject
                         WHERE e.kind = 'CUSTOMER'""").query(ReturnedCustomer.class).list();
    }
}
