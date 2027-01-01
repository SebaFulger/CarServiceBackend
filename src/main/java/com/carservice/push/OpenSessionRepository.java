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

    /** With a refresh token that still works. Without one the session has not been used for too long (ADR 0002). */
    @Query("""
            select s.id from UserSession s join User u on u.id = s.userId
            where s.id in :ids and s.revokedAt is null and s.expiresAt > :now and u.active and u.deletedAt is null
              and exists (select 1 from RefreshToken t
                          where t.sessionId = s.id and t.usedAt is null and t.retiredAt is null and t.expiresAt > :now)""")
    Set<UUID> findOpen(Collection<UUID> ids, Instant now);

    /** Holds off whatever would end or delete the session until this transaction is over. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s.id from UserSession s where s.id = :id and s.revokedAt is null")
    Optional<UUID> findAndLockShared(UUID id);
}
