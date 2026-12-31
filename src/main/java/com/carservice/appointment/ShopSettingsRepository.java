package com.carservice.appointment;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** A shop has one row at most. */
interface ShopSettingsRepository extends Repository<ShopSettings, UUID> {

    ShopSettings saveAndFlush(ShopSettings settings);

    @Query("select s from ShopSettings s")
    Optional<ShopSettings> find();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ShopSettings s")
    Optional<ShopSettings> findAndLock();
}
