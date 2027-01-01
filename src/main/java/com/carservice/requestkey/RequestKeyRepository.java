package com.carservice.requestkey;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface RequestKeyRepository extends Repository<RequestKey, UUID> {

    /**
     * Waits for a transaction that has just written the same key. Hibernate gives a shop to every row that it saves and to
     * every query, but not to an insert like this one.
     *
     * @return 0 if the key is there already
     */
    @Modifying
    @Query("""
            insert into RequestKey (id, shopId, key, operation, createdAt)
            values (:id, :shopId, :key, :operation, :now)
            on conflict on constraint uq_request_keys_key do nothing""")
    int insertIfNew(UUID id, UUID shopId, UUID key, KeyedOperation operation, Instant now);

    Optional<RequestKey> findByKey(UUID key);

    @Modifying
    @Query("update RequestKey k set k.result = :result where k.key = :key")
    void setResult(UUID key, UUID result);

    @Modifying
    @Query("delete from RequestKey k where k.createdAt < :before")
    int deleteOlderThan(Instant before);
}
