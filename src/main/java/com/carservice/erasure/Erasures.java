package com.carservice.erasure;

import com.carservice.common.time.SqlTime;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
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

    /** Someone who has deleted their account and is in the database again. */
    record ReturnedUser(UUID shopId, UUID id) {}

    record ErasedCustomer(UUID id, Instant erasedAt) {}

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

    /** The time is that of the first erasure, also if it had to be repeated after a restore. */
    List<ErasedCustomer> findErasedCustomers(UUID shopId, Instant since) {
        return jdbc.sql("""
                        SELECT subject AS id, erased_at FROM erasures
                         WHERE shop_id = :shopId AND kind = 'CUSTOMER' AND erased_at > :since""")
                .param("shopId", shopId)
                .param("since", SqlTime.utc(since))
                .query((row, number) -> new ErasedCustomer(
                        row.getObject("id", UUID.class),
                        row.getObject("erased_at", OffsetDateTime.class).toInstant()))
                .list();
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

    /** The row stays, and all that it says is this name. Does nothing if the shop has no such user. */
    void eraseUser(UUID shopId, UUID userId, String name) {
        jdbc.sql("SELECT erase_user(:shopId, :userId, :name, :now)")
                .param("shopId", shopId)
                .param("userId", userId)
                .param("name", name)
                .param("now", SqlTime.utc(clock.instant()))
                .query()
                .listOfRows();
    }

    /** By the address that erase_user() gives them. */
    List<ReturnedUser> findReturnedUsers() {
        return jdbc.sql("""
                        SELECT u.shop_id, u.id FROM erasures e
                          JOIN users u ON u.shop_id = e.shop_id AND u.id = e.subject
                         WHERE e.kind = 'USER' AND u.email <> u.id || '@deleted.invalid'""").query(ReturnedUser.class).list();
    }

    List<ReturnedCustomer> findReturnedCustomers() {
        return jdbc.sql("""
                        SELECT c.shop_id, c.id FROM erasures e
                          JOIN customers c ON c.shop_id = e.shop_id AND c.id = e.subject
                         WHERE e.kind = 'CUSTOMER'""").query(ReturnedCustomer.class).list();
    }
}
