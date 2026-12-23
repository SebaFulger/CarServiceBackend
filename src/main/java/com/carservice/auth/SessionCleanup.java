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

    SessionCleanup(SessionService sessions, LoginThrottle throttle) {
        this.sessions = sessions;
        this.throttle = throttle;
    }

    @Scheduled(cron = "${app.session.cleanup-cron}")
    void deleteEnded() {
        int endedSessions = TenantScope.inSystem(sessions::deleteEnded);
        int endedLocks = throttle.deleteExpired();
        log.info("Deleted {} ended sessions and {} expired sign-in counters", endedSessions, endedLocks);
    }
}
