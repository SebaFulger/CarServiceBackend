package com.carservice.auth;

import com.carservice.tenancy.TenantScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes what has ended in every shop. Nothing depends on it running: an ended session no longer gives access. */
@Component
class SessionCleanup {

    private static final Logger log = LoggerFactory.getLogger(SessionCleanup.class);

    private final SessionService sessions;
    private final LoginThrottle throttle;
    private final Registrations registrations;

    SessionCleanup(SessionService sessions, LoginThrottle throttle, Registrations registrations) {
        this.sessions = sessions;
        this.throttle = throttle;
        this.registrations = registrations;
    }

    @Scheduled(cron = "${app.session.cleanup-cron}")
    void deleteEnded() {
        int endedSessions = TenantScope.inSystem(sessions::deleteEnded);
        int endedLocks = throttle.deleteExpired();
        int unconfirmed = registrations.deleteExpired();
        log.info(
                "Deleted {} ended sessions, {} expired sign-in counters and {} unconfirmed registrations",
                endedSessions,
                endedLocks,
                unconfirmed);
    }
}
