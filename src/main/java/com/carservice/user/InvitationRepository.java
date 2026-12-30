package com.carservice.user;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface InvitationRepository extends Repository<Invitation, UUID> {

    Invitation save(Invitation invitation);

    void delete(Invitation invitation);

    Page<Invitation> findAll(Pageable page);

    Optional<Invitation> findByTokenHash(String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Invitation i where i.id = :id")
    Optional<Invitation> findAndLock(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Invitation i where i.tokenHash = :hash")
    Optional<Invitation> findAndLock(String hash);

    /** Waits for whoever is accepting one of them at this moment. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Invitation i where i.invitedBy = :userId order by i.id")
    List<Invitation> findAndLockAllBy(UUID userId);

    /** Waits for someone who is accepting it at this moment. */
    @Modifying
    @Query("delete from Invitation i where i.email = :email")
    void deleteByEmail(String email);

    @Modifying
    @Query("delete from Invitation i where i.expiresAt <= :time")
    int deleteExpiredBefore(Instant time);
}
