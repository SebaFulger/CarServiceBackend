package com.carservice.shop;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface ShopRepository extends Repository<Shop, UUID> {

    Shop save(Shop shop);

    Shop saveAndFlush(Shop shop);

    Optional<Shop> findById(UUID id);

    /** For a job that opens the scope of one after the other. */
    @Query("select s.id from Shop s where s.status = ACTIVE order by s.id")
    List<UUID> findActiveIds();

    /** The same, for a job that depends on the time of day there. */
    @Query(
            "select new com.carservice.shop.ActiveShop(s.id, s.timeZone) from Shop s where s.status = ACTIVE order by s.id")
    List<ActiveShop> findActive();

    /** Keeps the currency as it is until this transaction is over. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from Shop s where s.id = :id")
    Optional<Shop> findAndLockShared(UUID id);

    /** Makes changes to the team, and to the shop, wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Shop s where s.id = :id")
    Optional<Shop> findAndLock(UUID id);
}
