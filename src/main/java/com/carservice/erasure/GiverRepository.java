package com.carservice.erasure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Finds the givers of {@link ErasureLimit} in the log. The database does the counting: a shop can write any number of
 * entries in a month, and all shops share the memory of the API.
 *
 * <p>A giver is named by {@code before}, or by the vehicle if it had no customer. Whoever had one of the vehicles counts,
 * not only the last one, or a detour over a third customer would hide the others.
 */
interface GiverRepository extends Repository<ErasableVehicle, UUID> {

    /** The customer is the only field in entries of these two actions, so it is always the first. */
    String GIVER = "coalesce(cast(function('jsonb_extract_path_text', e.changes, '0', 'before') as string),"
            + " cast(e.subject as string))";

    String ENTRIES = """
             from AuditEntry e
            where e.subjectType = com.carservice.audit.AuditSubject.VEHICLE
              and e.action in (com.carservice.audit.AuditAction.CUSTOMER_CHANGED,
                               com.carservice.audit.AuditAction.CUSTOMER_CORRECTED)
              and e.occurredAt > :since
            """;

    /** @return for each giver of the vehicles that the customer has now when they last gave one away, the newest first */
    @Query("select max(e.occurredAt)" + ENTRIES + " and " + GIVER + " <> cast(:customerId as string)"
            + " and e.subject in (select v.id from ErasableVehicle v where v.customerId = :customerId)"
            + " group by " + GIVER + " order by max(e.occurredAt) desc")
    List<Instant> findLastGifts(UUID customerId, Instant since, Limit limit);

    /**
     * The same for somebody who is erased, of whom there is only the log. Their vehicles are those that were given to them
     * last. Reads all entries, but only once: with the vehicles in a subquery PostgreSQL may look for them again for each
     * entry, which took minutes.
     */
    @Query("select count(distinct g.giver) from (select " + GIVER + " as giver,"
            + " first_value(cast(function('jsonb_extract_path_text', e.changes, '0', 'after') as string))"
            + " over (partition by e.subject order by e.occurredAt desc) as customer" + ENTRIES + ") g"
            + " where g.customer = cast(:customerId as string) and g.giver <> g.customer")
    int countGiversTo(UUID customerId, Instant since);
}
