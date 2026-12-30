package com.carservice.push;

import com.carservice.user.User;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** This package lies below the one that owns sessions, so the query names the entity and the code does not use it. */
interface OpenSessionRepository extends Repository<User, UUID> {

    @Query("""
            select s.id from UserSession s join User u on u.id = s.userId
            where s.id in :ids and s.revokedAt is null and s.expiresAt > :now and u.active and u.deletedAt is null""")
    Set<UUID> findOpen(Collection<UUID> ids, Instant now);

    /** Holds off whatever would end or delete the session until this transaction is over. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s.id from UserSession s where s.id = :id and s.revokedAt is null")
    Optional<UUID> findAndLockShared(UUID id);
}
