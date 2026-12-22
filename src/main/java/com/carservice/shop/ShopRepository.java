package com.carservice.shop;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface ShopRepository extends Repository<Shop, UUID> {

    Shop save(Shop shop);

    Shop saveAndFlush(Shop shop);

    Optional<Shop> findById(UUID id);

    /** Makes changes to the team wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Shop s where s.id = :id")
    Optional<Shop> findAndLock(UUID id);
}
