package com.carservice.message;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;

interface CustomerMessageRepository extends Repository<CustomerMessage, UUID> {

    CustomerMessage save(CustomerMessage message);

    void flush();

    /**
     * Of all shops, if the caller has opened the system scope. Of those that are due at the same moment, such as at ten, the
     * one that was planned first: what had no room yesterday comes before what is new.
     */
    @Query("""
            select new com.carservice.message.DueMessage(m.shopId, m.id)
            from CustomerMessage m where m.status = WAITING and m.dueAt <= :now order by m.dueAt, m.createdAt, m.id""")
    List<DueMessage> findDue(Instant now, Limit limit);

    /** Of all shops, if the caller has opened the system scope. What was refused once waits as well, though it is due later. */
    @Query("""
            select new com.carservice.message.WaitingSince(s.timeZone, m.kind, min(m.createdAt))
            from CustomerMessage m join Shop s on s.id = m.shopId
            where m.status = WAITING and (m.dueAt <= :now or m.attempts > 0)
            group by s.timeZone, m.kind""")
    List<WaitingSince> findOldestWaiting(Instant now);

    /** Of all shops, if the caller has opened the system scope. Whoever was erased has no link any more. */
    @Query("""
            select new com.carservice.message.LinkOwner(m.shopId, m.customerId)
            from CustomerMessage m where m.linkHash = :linkHash and m.customerId is not null""")
    Optional<LinkOwner> findByLinkHash(String linkHash);

    /** The appointment that a message is about, which has to be locked before the message. Empty for anything else. */
    @Query("""
            select m.subjectId from CustomerMessage m
            where m.id = :id and m.kind in (APPOINTMENT, APPOINTMENT_REMINDER)""")
    Optional<UUID> findAppointmentOf(UUID id);

    /** Empty as well if it is not due any more, or if another transaction works on it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("select m from CustomerMessage m where m.id = :id and m.status = WAITING and m.dueAt <= :now")
    Optional<CustomerMessage> findAndLockIfDue(UUID id, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from CustomerMessage m where m.id = :id")
    Optional<CustomerMessage> findAndLock(UUID id);

    @Query("""
            select count(m) > 0 from CustomerMessage m
            where m.customerId = :customerId and m.vehicleId = :vehicleId and m.kind = :kind
              and m.subjectId = :subjectId and m.occasion = :occasion""")
    boolean exists(UUID customerId, UUID vehicleId, MessageKind kind, UUID subjectId, String occasion);

    /** The appointment has to be locked before. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select m from CustomerMessage m
            where m.kind = APPOINTMENT and m.status = WAITING and m.subjectId = :appointmentId""")
    Optional<CustomerMessage> findAndLockWaitingNotice(UUID appointmentId);

    @Query("""
            select count(m) > 0 from CustomerMessage m
            where m.kind = APPOINTMENT and m.status = WAITING and m.subjectId = :appointmentId""")
    boolean hasWaitingNotice(UUID appointmentId);

    /**
     * Those that waited when a backup was made, which is a few minutes of work, or an evening. In the order in which an
     * erasure locks them.
     */
    @Query("""
            select distinct m.subjectId from CustomerMessage m
            where m.kind = APPOINTMENT and m.reason = RESTORED and m.subjectId is not null order by m.subjectId""")
    List<UUID> findAppointmentsOfRestoredNotices();

    /** Whether an address has said for good that it takes nothing. */
    @Query("""
            select count(m) > 0 from CustomerMessage m
            where m.customerId = :customerId and m.recipient = :recipient and m.reason = ADDRESS_REFUSED""")
    boolean isRefused(UUID customerId, String recipient);

    /** What is due and may be heard of, in the whole shop. */
    @Query(PAST)
    List<PastMessage> findPast(Instant since);

    @Query(PAST + " and m.vehicleId in :vehicleIds")
    List<PastMessage> findPastOf(Collection<UUID> vehicleIds, Instant since);

    /** What the customers of these appointments have heard about them since then, or will. */
    @Query("""
            select new com.carservice.message.VisitMessage(m.id, m.subjectId, m.dueAt) from CustomerMessage m
            where m.kind in (APPOINTMENT, APPOINTMENT_REMINDER) and m.subjectId in :appointmentIds
              and m.status in (WAITING, UNKNOWN, SENT) and m.dueAt >= :since""")
    List<VisitMessage> findAboutVisits(Collection<UUID> appointmentIds, Instant since);

    /**
     * How many have left since then, or have been refused. The day on which a message was planned bounds the search, because
     * there is an index for it.
     *
     * @param customerId null for the whole shop
     */
    @Query("""
            select count(m) from CustomerMessage m
            where m.createdAt >= :plannedSince and m.dueAt >= :since and m.channel <> PHONE
              and m.status in (UNKNOWN, SENT, FAILED)
              and m.customerId is not distinct from coalesce(:customerId, m.customerId)""")
    long countLeft(@Nullable UUID customerId, Instant since, Instant plannedSince);

    @Modifying
    @Query("""
            update CustomerMessage m set m.status = SKIPPED, m.reason = :reason
            where m.status = WAITING and m.customerId = :customerId""")
    void skipWaitingOf(UUID customerId, MessageReason reason);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from CustomerMessage m where m.vehicleId = :vehicleId and m.status = WAITING order by m.id")
    List<CustomerMessage> findAndLockWaitingOf(UUID vehicleId);

    /**
     * Newest first. A filter that is null leaves nothing out. Only the ids: with all that they name, PostgreSQL would put
     * every message of the shop together before it finds the first twenty.
     */
    @Query(
            value = "select m.id " + LISTED + " order by m.createdAt desc, m.id desc",
            countQuery = "select count(m) " + LISTED)
    Page<UUID> findIds(
            @Nullable UUID customerId, @Nullable UUID appointmentId, @Nullable MessageStatus status, Pageable page);

    /** Newest first. */
    @Query("select m.id from CustomerMessage m where m.customerId = :customerId order by m.createdAt desc, m.id desc")
    List<UUID> findIdsOfCustomer(UUID customerId, Limit limit);

    /** Newest first. Without those that are gone, or whose customer is. */
    @Query("""
            select new com.carservice.message.CustomerMessageRow(m, v, t.name, u)
            from CustomerMessage m
                 left join Vehicle v on v.id = m.vehicleId
                 left join JobTemplate t on t.id = m.subjectId and m.kind = MAINTENANCE
                 left join User u on u.id = m.createdBy
            where m.customerId is not null and m.id in :ids
            order by m.createdAt desc, m.id desc""")
    List<CustomerMessageRow> findRows(Collection<UUID> ids);

    /** In all shops, if the caller has opened the system scope. */
    @Modifying
    @Query("delete from CustomerMessage m where m.createdAt < :before")
    int deleteOlderThan(Instant before);

    String PAST = """
            select new com.carservice.message.PastMessage(
                m.id, m.customerId, m.vehicleId, m.kind, m.subjectId, m.occasion, m.channel, m.status, m.reason, m.dueAt)
            from CustomerMessage m
            where m.createdAt >= :since and m.customerId is not null
              and m.kind in (INSPECTION, INSURANCE, ROAD_TAX, MAINTENANCE)""";

    String LISTED = """
            from CustomerMessage m
            where m.customerId is not null
              and m.customerId = coalesce(:customerId, m.customerId)
              and (:appointmentId is null
                   or m.subjectId = :appointmentId and m.kind in (APPOINTMENT, APPOINTMENT_REMINDER))
              and m.status = coalesce(:status, m.status)
            """;
}
