package com.carservice.audit;

import com.carservice.audit.AuditEntryResponse.Person;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.time.Days;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the log. */
@Service
class AuditLogService {

    private final AuditEntryRepository entries;

    AuditLogService(AuditEntryRepository entries) {
        this.entries = entries;
    }

    @Transactional(readOnly = true)
    PageResponse<AuditEntryResponse> list(UUID shopId, AuditFilter filter, Pageable page) {
        Days.requireInOrder(filter.from(), filter.to());
        Page<AuditEntry> found = entries.findAll(filter.in(entries.findTimeZone(shopId)), page);
        Map<UUID, Person> people = peopleIn(found);
        return PageResponse.from(found.map(entry -> AuditEntryResponse.from(entry, people.get(entry.getUserId()))));
    }

    private Map<UUID, Person> peopleIn(Page<AuditEntry> page) {
        Set<UUID> ids = page.stream()
                .map(AuditEntry::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return entries.findPeople(ids).stream().collect(Collectors.toMap(Person::id, Function.identity()));
    }
}
