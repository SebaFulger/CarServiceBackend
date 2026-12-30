package com.carservice.audit;

import com.carservice.audit.AuditEntryResponse.Person;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * This package lies below the ones that own people and shops, so the queries name those entities and the code does not
 * use them.
 */
interface AuditEntryRepository extends Repository<AuditEntry, UUID> {

    AuditEntry save(AuditEntry entry);

    Page<AuditEntry> findAll(Specification<AuditEntry> filter, Pageable page);

    /** Oldest first. Reads the whole entries, because their changes are JSON. */
    @Query("""
            select e from AuditEntry e
            where e.subjectType = :subject and e.occurredAt > :since and e.action in :actions
            order by e.occurredAt, e.id""")
    List<AuditEntry> findActions(AuditSubject subject, Collection<AuditAction> actions, Instant since);

    /** Also finds people who have left. */
    @Query("select new com.carservice.audit.AuditEntryResponse$Person(u.id, u.fullName) from User u where u.id in :ids")
    List<Person> findPeople(Collection<UUID> ids);

    @Query("select s.timeZone from Shop s where s.id = :shopId")
    ZoneId findTimeZone(UUID shopId);
}
