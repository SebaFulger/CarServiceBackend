package com.carservice.auth;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface AccountLinkRepository extends Repository<AccountLink, UUID> {

    AccountLink save(AccountLink link);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from AccountLink l where l.userId = :userId and l.kind = :kind")
    Optional<AccountLink> findAndLock(UUID userId, AccountLinkKind kind);

    /** Only the id, because the user has to be locked before the link is read. */
    @Query("select l.userId from AccountLink l where l.tokenHash = :hash and l.kind = :kind and l.expiresAt > :now")
    Optional<UUID> findUserId(String hash, AccountLinkKind kind, Instant now);

    @Query("select l from AccountLink l where l.tokenHash = :hash")
    Optional<AccountLink> findByTokenHash(String hash);

    @Modifying
    @Query("delete from AccountLink l where l.userId = :userId and l.kind = :kind")
    void deleteOfKind(UUID userId, AccountLinkKind kind);

    @Modifying
    @Query("delete from AccountLink l where l.userId = :userId")
    void deleteAll(UUID userId);

    @Modifying
    @Query("delete from AccountLink l where l.expiresAt <= :time")
    int deleteExpiredBefore(Instant time);
}
