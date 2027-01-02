package com.carservice.user;

import com.carservice.audit.AuditHistory;
import com.carservice.audit.AuditSubject;
import com.carservice.tenancy.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who gets a warning when somebody closes the shop or erases a customer (ADR 0011). Whoever does that with a stolen
 * password would first deactivate, demote or remove the other owners, so they are told as well.
 */
@Component
public class OwnersToTell {

    private static final Duration STILL_TOLD_FOR = Duration.ofDays(30);

    private final UserRepository users;
    private final AuditHistory history;
    private final Clock clock;

    OwnersToTell(UserRepository users, AuditHistory history, Clock clock) {
        this.users = users;
        this.history = history;
        this.clock = clock;
    }

    /** Each address once, also if somebody was removed and invited again. */
    public List<String> findEmails() {
        Instant since = clock.instant().minus(STILL_TOLD_FOR);
        Set<UUID> former = history.findThoseThatLost(AuditSubject.USER, "role", Role.OWNER.name(), since);
        return users.findEmailsOfOwnersAnd(former);
    }
}
