package com.carservice.document;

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

interface ShareLinkRepository extends Repository<ShareLink, UUID> {

    ShareLink saveAndFlush(ShareLink link);

    /**
     * Everything that can stop a link is asked in this one query, so that no answer takes longer than another and tells
     * why. The vehicle and the job have to be there: the release before this one deletes them and leaves their links.
     */
    @Query("select l " + WORKING + " and l.tokenHash = :tokenHash and s.status = ACTIVE")
    Optional<ShareLink> findWorking(String tokenHash, Instant now);

    /** Newest first. */
    @Query(
            value = "select l " + WORKING + " and l.vehicleId = :vehicleId order by l.createdAt desc, l.id desc",
            countQuery = "select count(l) " + WORKING + " and l.vehicleId = :vehicleId")
    Page<ShareLink> findWorkingOfVehicle(UUID vehicleId, Instant now, Pageable page);

    /** So that a second deletion waits and then finds nothing. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from ShareLink l where l.id = :id")
    Optional<ShareLink> findAndLock(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from ShareLink l where l.vehicleId = :vehicleId order by l.id")
    List<ShareLink> findAndLockAllOfVehicle(UUID vehicleId);

    @Modifying
    @Query("delete from ShareLink l where l.id = :id")
    void deleteById(UUID id);

    @Modifying
    @Query("delete from ShareLink l where l.vehicleId = :vehicleId")
    void deleteAllOfVehicle(UUID vehicleId);

    @Modifying
    @Query("delete from ShareLink l where l.serviceRecordId = :serviceRecordId")
    void deleteAllOfRecord(UUID serviceRecordId);

    @Modifying
    @Query("delete from ShareLink l where l.expiresAt <= :now")
    int deleteExpired(Instant now);

    String WORKING = """
            from ShareLink l
                 join Shop s on s.id = l.shopId
                 join Vehicle v on v.id = l.vehicleId
                 left join ServiceRecord r on r.id = l.serviceRecordId
            where l.expiresAt > :now and (l.serviceRecordId is null or r.id is not null)
            """;
}
