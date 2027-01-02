package com.carservice.message;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
     * Of all shops, if the caller has opened the system scope. They take turns, so that no shop holds up the others: first one
     * of each, then a second. Appointments come before reminders. Of one shop, and of those that are due at the same moment,
     * such as at ten, the one that was planned first: what had no room yesterday comes before what is new.
     *
     * @param after the shop that was served last, so that the next ones begin
     */
    @Query("""
            select new com.carservice.message.DueMessage(d.shopId, d.id)
            from (select m.shopId as shopId, m.id as id,
                         case when m.kind in (APPOINTMENT, APPOINTMENT_REMINDER) then 0 else 1 end as urgency,
                         row_number() over (
                             partition by m.shopId
                             order by case when m.kind in (APPOINTMENT, APPOINTMENT_REMINDER) then 0 else 1 end,
                                      m.dueAt, m.createdAt, m.id) as turn
                  from CustomerMessage m where m.status = WAITING and m.dueAt <= :now) d
            where d.turn <= :ofOneShop
            order by d.urgency, d.turn, case when d.shopId > :after then 0 else 1 end, d.shopId""")
    List<DueMessage> findDue(Instant now, UUID after, long ofOneShop, Limit limit);

    /** Of all shops, if the caller has opened the system scope. What was refused once waits as well, though it is due later. */
    @Query("""
            select new com.carservice.message.WaitingSince(s.timeZone, m.kind, min(m.createdAt))
            from CustomerMessage m join Shop s on s.id = m.shopId
            where m.status = WAITING and (m.dueAt <= :now or m.attempts > 0)
              and not exists (select 1 from ShopSettings held where held.shopId = m.shopId and held.messagesHeld = true)
            group by s.timeZone, m.kind""")
    List<WaitingSince> findOldestWaiting(Instant now);

    /** Of all shops, if the caller has opened the system scope. Whoever was erased has no link any more. */
    @Query("""
            select new com.carservice.message.LinkOwner(m.shopId, m.customerId, m.recipient)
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

    @Query("""
            select m from CustomerMessage m
            where m.kind = APPOINTMENT and m.status = WAITING and m.subjectId = :appointmentId""")
    Optional<CustomerMessage> findWaitingNotice(UUID appointmentId);

    @Query("""
            select m from CustomerMessage m
            where m.customerId = :customerId and m.vehicleId = :vehicleId and m.kind = APPOINTMENT_REMINDER
              and m.subjectId = :appointmentId and m.occasion = :occasion""")
    Optional<CustomerMessage> findReminder(UUID customerId, UUID vehicleId, UUID appointmentId, String occasion);

    /** What has left about an appointment to its customer, or may have, the last one first. */
    @Query("""
            select m from CustomerMessage m
            where m.kind in (APPOINTMENT, APPOINTMENT_REMINDER) and m.subjectId = :appointmentId
              and m.customerId = :customerId and m.status in (UNKNOWN, SENT)
            order by m.dueAt desc, m.id desc""")
    List<CustomerMessage> findLeft(UUID appointmentId, UUID customerId, Limit limit);

    /**
     * Who had an appointment before, and was told last that it is on a day that is not over. Only what has left counts, or may
     * have.
     *
     * @param customerId who has it now, or null for nobody
     */
    @Query("""
            select new com.carservice.message.FormerCustomer(c, m.aboutOn)
            from CustomerMessage m join Customer c on c.id = m.customerId
            where m.kind in (APPOINTMENT, APPOINTMENT_REMINDER) and m.subjectId = :appointmentId
              and m.customerId is distinct from :customerId and m.status in (UNKNOWN, SENT)
              and m.aboutOn >= :today and m.occasion not like concat('%', :cancelled)
              and not exists (
                  select 1 from CustomerMessage later
                  where later.kind in (APPOINTMENT, APPOINTMENT_REMINDER) and later.subjectId = :appointmentId
                    and later.customerId = m.customerId and later.status in (UNKNOWN, SENT)
                    and (later.dueAt > m.dueAt or later.dueAt = m.dueAt and later.id > m.id))
            order by m.dueAt desc, m.id desc""")
    List<FormerCustomer> findFormerCustomers(
            UUID appointmentId, @Nullable UUID customerId, LocalDate today, String cancelled, Limit limit);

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
    List<UUID> findAppointmentsOfRestoredNotices(Limit limit);

    /**
     * Those of these addresses that have said for good that they take nothing, whichever customer has them.
     *
     * @param addresses as they are compared, like the answer
     */
    @Query("""
            select distinct cast(function('mailbox_key', m.recipient) as string) from CustomerMessage m
            where function('mailbox_key', m.recipient) in :addresses and m.reason = ADDRESS_REFUSED""")
    Set<String> findRefused(Collection<String> addresses);

    @Query(ABOUT_PAPER + "INSPECTION and m.occasion in ("
            + "concat(cast(v.inspectionExpiresOn as string), '/30'), "
            + "concat(cast(v.inspectionExpiresOn as string), '/7'), "
            + "concat(cast(v.inspectionExpiresOn as string), '/PHONE'))" + OF_THESE)
    List<PastMessage> findAboutInspections(Collection<UUID> vehicleIds);

    @Query(ABOUT_PAPER + "INSURANCE and m.occasion in ("
            + "concat(cast(v.insuranceExpiresOn as string), '/30'), "
            + "concat(cast(v.insuranceExpiresOn as string), '/7'), "
            + "concat(cast(v.insuranceExpiresOn as string), '/PHONE'))" + OF_THESE)
    List<PastMessage> findAboutInsurances(Collection<UUID> vehicleIds);

    @Query(ABOUT_PAPER + "ROAD_TAX and m.occasion in ("
            + "concat(cast(v.roadTaxExpiresOn as string), '/30'), "
            + "concat(cast(v.roadTaxExpiresOn as string), '/7'), "
            + "concat(cast(v.roadTaxExpiresOn as string), '/PHONE'))" + OF_THESE)
    List<PastMessage> findAboutRoadTaxes(Collection<UUID> vehicleIds);

    /** Since the work was done the last time: one message and one call at most. */
    @Query(PAST + """
            from Vehicle v
                 join MaintenanceRule r on r.vehicleId = v.id
                 join CustomerMessage m on m.customerId = v.customerId and m.vehicleId = v.id and m.kind = MAINTENANCE
                      and m.subjectId = r.jobTemplateId
                      and m.occasion in (cast(r.lastDoneOn as string), concat(cast(r.lastDoneOn as string), '/PHONE'))
            where v.id in :vehicleIds""")
    List<PastMessage> findAboutMaintenance(Collection<UUID> vehicleIds);

    /** When the customers of now heard last of their work, or will, or may have. Only since then. */
    @Query("""
            select new com.carservice.message.WorkToldAt(v.id, r.jobTemplateId, max(m.dueAt))
            from Vehicle v
                 join MaintenanceRule r on r.vehicleId = v.id
                 join CustomerMessage m on m.customerId = v.customerId and m.vehicleId = v.id and m.kind = MAINTENANCE
                      and m.subjectId = r.jobTemplateId and m.dueAt > :since and m.status in (WAITING, UNKNOWN, SENT)
                      and m.id is distinct from :otherThan
            where v.id in :vehicleIds
            group by v.id, r.jobTemplateId""")
    List<WorkToldAt> findWorkToldSince(Collection<UUID> vehicleIds, Instant since, @Nullable UUID otherThan);

    /** What the customers of now of these appointments have heard about them since then, or will. */
    @Query("""
            select new com.carservice.message.VisitMessage(m.id, m.subjectId, m.dueAt)
            from CustomerMessage m join Appointment a on a.id = m.subjectId and a.customerId = m.customerId
            where m.kind in (APPOINTMENT, APPOINTMENT_REMINDER) and m.subjectId in :appointmentIds
              and m.status in (WAITING, UNKNOWN, SENT) and m.dueAt >= :since""")
    List<VisitMessage> findAboutVisits(Collection<UUID> appointmentIds, Instant since);

    /**
     * How many have left since then, or have been refused. Not those that nobody was asked to send.
     *
     * @param plannedSince see {@link ReminderWindow#LONGEST_WAIT}
     */
    String LEFT = """
            select count(m) from CustomerMessage m
            where m.createdAt >= :plannedSince and m.dueAt >= :since and m.channel <> PHONE
              and (m.status in (UNKNOWN, SENT) or m.status = FAILED and m.attempts > 0)""";

    /** In the whole shop. */
    @Query(LEFT)
    long countLeft(Instant since, Instant plannedSince);

    /** To one of these addresses, whichever customers have it. */
    @Query(LEFT + " and function('mailbox_key', m.recipient) in :addresses")
    long countLeftTo(Collection<String> addresses, Instant since, Instant plannedSince);

    /** When calls were noted since then, newest first. Also those of customers who were erased since. */
    @Query(
            "select m.createdAt from CustomerMessage m where m.channel = PHONE and m.createdAt > :since order by m.createdAt desc")
    List<Instant> findCalls(Instant since, Pageable page);

    /** All reminders of papers and work that could leave now, and that still help at the next moment. */
    @Modifying
    @Query("update CustomerMessage m set m.dueAt = :next, m.attempts = 0 where m.expiresAt > :next and "
            + WAITING_REMINDERS)
    void moveReminders(Instant now, Instant next);

    @Modifying
    @Query("update CustomerMessage m set m.status = SKIPPED, m.reason = SHOP_LIMIT where m.expiresAt <= :next and "
            + WAITING_REMINDERS)
    void skipReminders(Instant now, Instant next);

    /** The same for those that can only go by SMS. What could go by email as well does not have to wait. */
    @Modifying
    @Query("update CustomerMessage m set m.dueAt = :next, m.attempts = 0 where m.expiresAt > :next and " + ONLY_BY_SMS
            + WAITING_REMINDERS)
    void moveSmsReminders(Instant now, Instant next);

    @Modifying
    @Query("update CustomerMessage m set m.status = SKIPPED, m.reason = SHOP_LIMIT where m.expiresAt <= :next and "
            + ONLY_BY_SMS + WAITING_REMINDERS)
    void skipSmsReminders(Instant now, Instant next);

    String ONLY_BY_SMS = """
            m.channel = SMS and m.customerId in (
                select c.id from Customer c
                where c.emailConsentAt is null or c.email is null
                   or exists (select 1 from CustomerMessage f where function('mailbox_key', f.recipient) = function('mailbox_key', c.email) and f.reason = ADDRESS_REFUSED))
            and\s""";

    String WAITING_REMINDERS = """
            m.status = WAITING and m.dueAt <= :now and m.kind in (INSPECTION, INSURANCE, ROAD_TAX, MAINTENANCE)""";

    /**
     * How many SMS may be billed that were handed over since then. A refused one has none. Of all shops, if the caller has
     * opened the system scope.
     */
    @Query("""
            select coalesce(sum(m.parts), 0) from CustomerMessage m
            where m.channel = SMS and m.createdAt >= :plannedSince and m.dueAt >= :since""")
    long countParts(Instant since, Instant plannedSince);

    /** Those that are counted above, the oldest first. Of all shops, if the caller has opened the system scope. */
    @Query("""
            select new com.carservice.message.SentSms(m.dueAt, m.parts) from CustomerMessage m
            where m.channel = SMS and m.parts > 0 and m.createdAt >= :plannedSince and m.dueAt >= :since
            order by m.dueAt""")
    List<SentSms> findSentSms(Instant since, Instant plannedSince, Limit limit);

    @Modifying
    @Query("""
            update CustomerMessage m set m.status = SKIPPED, m.reason = :reason
            where m.status = WAITING and m.customerId = :customerId""")
    void skipWaitingOf(UUID customerId, MessageReason reason);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select m from CustomerMessage m
            where m.vehicleId = :vehicleId and m.status = WAITING and m.kind not in (APPOINTMENT, APPOINTMENT_REMINDER)
            order by m.id""")
    List<CustomerMessage> findAndLockWaitingRemindersOf(UUID vehicleId);

    /**
     * Newest first. A filter that is null leaves nothing out. Only the ids: with all that they name, PostgreSQL would put
     * every message of the shop together before it finds the first twenty.
     */
    @Query(
            value = "select m.id " + LISTED + " order by m.createdAt desc, m.id desc",
            countQuery = "select count(m) " + LISTED)
    Page<UUID> findIds(
            @Nullable UUID customerId,
            @Nullable UUID appointmentId,
            @Nullable UUID vehicleId,
            @Nullable MessageStatus status,
            Pageable page);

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
                m.id, m.customerId, m.vehicleId, m.kind, m.subjectId, m.occasion, m.channel, m.status, m.dueAt)
            """;

    /** Of the customers of now and the day of now: two messages and one call at most, see {@link Topic}. */
    String ABOUT_PAPER = PAST + """
            from Vehicle v
                 join CustomerMessage m on m.customerId = v.customerId and m.vehicleId = v.id and m.subjectId = v.id
                      and m.kind =\s""";

    String OF_THESE = " where v.id in :vehicleIds";

    String LISTED = """
            from CustomerMessage m
            where m.customerId is not null
              and m.customerId = coalesce(:customerId, m.customerId)
              and (:appointmentId is null
                   or m.subjectId = :appointmentId and m.kind in (APPOINTMENT, APPOINTMENT_REMINDER))
              and m.vehicleId = coalesce(:vehicleId, m.vehicleId)
              and m.status = coalesce(:status, m.status)
            """;
}
