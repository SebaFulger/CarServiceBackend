package com.carservice.auth;

import com.carservice.tenancy.SignedInUser;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface UserSessionRepository extends Repository<UserSession, UUID> {

    UserSession save(UserSession session);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from UserSession s where s.id = :id")
    Optional<UserSession> findAndLock(UUID id);

    /** Runs on every request: empty once the session, the account or the shop no longer gives access. */
    @Query("""
            select new com.carservice.tenancy.SignedInUser(u.id, s.shopId, s.id, u.role)
            from UserSession s
            join User u on u.id = s.userId
            join Shop shop on shop.id = s.shopId
            where s.id = :id and s.revokedAt is null and s.expiresAt > :now
              and u.active and u.deletedAt is null
              and shop.status = com.carservice.shop.ShopStatus.ACTIVE""")
    Optional<SignedInUser> findSignedInUser(UUID id, Instant now);

    @Modifying
    @Query("update UserSession s set s.revokedAt = :now where s.userId = :userId and s.revokedAt is null")
    void revokeAll(UUID userId, Instant now);

    /** Of the whole shop. */
    @Modifying
    @Query("update UserSession s set s.revokedAt = :now where s.revokedAt is null")
    void revokeAll(Instant now);

    @Modifying
    @Query("""
            update UserSession s set s.revokedAt = :now
            where s.userId = :userId and s.id <> :keptId and s.revokedAt is null""")
    void revokeOthers(UUID userId, UUID keptId, Instant now);

    /** The database deletes the refresh tokens with their session. */
    @Modifying
    @Query("delete from UserSession s where s.expiresAt <= :now or s.revokedAt is not null")
    int deleteEnded(Instant now);
}
