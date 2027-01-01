package com.carservice.audit;

import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/** What to look for in the log. Everything is optional, and all of it has to match. Both days are included. */
record AuditFilter(
        @Nullable UUID subjectId,
        @Nullable UUID userId,
        @Nullable AuditAction action,
        @Nullable LocalDate from,
        @Nullable LocalDate to) {

    /** @param zone decides when a day begins and ends */
    Specification<AuditEntry> in(ZoneId zone) {
        return (entry, query, cb) -> {
            List<Predicate> conditions = new ArrayList<>();
            if (subjectId != null) {
                conditions.add(cb.equal(entry.get("subject"), subjectId));
            }
            if (userId != null) {
                conditions.add(cb.equal(entry.get("userId"), userId));
            }
            if (action != null) {
                conditions.add(cb.equal(entry.get("action"), action));
            }
            if (from != null) {
                conditions.add(cb.greaterThanOrEqualTo(
                        entry.get("occurredAt"), from.atStartOfDay(zone).toInstant()));
            }
            if (to != null) {
                conditions.add(cb.lessThan(
                        entry.get("occurredAt"),
                        to.plusDays(1).atStartOfDay(zone).toInstant()));
            }
            return cb.and(conditions);
        };
    }
}
