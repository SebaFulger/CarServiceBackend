package com.carservice.appointment;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;

/** A shop has one row at most. */
public interface ShopSettingsRepository extends Repository<ShopSettings, UUID> {

    ShopSettings saveAndFlush(ShopSettings settings);

    @Query("select s from ShopSettings s")
    Optional<ShopSettings> find();

    /** Also makes whatever counts the messages of a shop take turns. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ShopSettings s")
    Optional<ShopSettings> findAndLock();

    /** Empty as well while another transaction holds the lock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    @Query("select s from ShopSettings s")
    Optional<ShopSettings> findAndLockIfFree();

    /** The version stays, because no owner has changed anything. */
    @Modifying
    @Query("update ShopSettings s set s.messagesHeld = false")
    void releaseMessages();

    /** What Hibernate takes for it. */
    String SKIP_LOCKED = "-2";
}
