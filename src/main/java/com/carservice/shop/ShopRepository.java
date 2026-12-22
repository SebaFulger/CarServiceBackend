package com.carservice.shop;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

public interface ShopRepository extends Repository<Shop, UUID> {

    Shop save(Shop shop);

    Optional<Shop> findById(UUID id);
}
