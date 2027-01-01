package com.carservice.auth;

import com.carservice.appointment.AppointmentService;
import com.carservice.common.security.LoginThrottle;
import com.carservice.document.ShareLinkService;
import com.carservice.message.CustomerMessageService;
import com.carservice.requestkey.RequestKeys;
import com.carservice.tenancy.TenantScope;
import com.carservice.user.InvitationService;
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
    private final InvitationService invitations;
    private final ShareLinkService shareLinks;
    private final RequestKeys requestKeys;
    private final AppointmentService appointments;
    private final CustomerMessageService messages;

    SessionCleanup(
            SessionService sessions,
            LoginThrottle throttle,
            Registrations registrations,
            InvitationService invitations,
            ShareLinkService shareLinks,
            RequestKeys requestKeys,
            AppointmentService appointments,
            CustomerMessageService messages) {
        this.sessions = sessions;
        this.throttle = throttle;
        this.registrations = registrations;
        this.invitations = invitations;
        this.shareLinks = shareLinks;
        this.requestKeys = requestKeys;
        this.appointments = appointments;
        this.messages = messages;
    }

    @Scheduled(cron = "${app.session.cleanup-cron}")
    void deleteEnded() {
        int endedSessions = TenantScope.inSystem(sessions::deleteEnded);
        int endedLocks = throttle.deleteExpired();
        int unconfirmed = registrations.deleteExpired();
        int unanswered = TenantScope.inSystem(invitations::deleteExpired);
        int expiredShares = TenantScope.inSystem(shareLinks::deleteExpired);
        int oldKeys = TenantScope.inSystem(requestKeys::deleteOld);
        int oldContacts = TenantScope.inSystem(appointments::forgetOldContacts);
        int oldMessages = TenantScope.inSystem(messages::deleteOld);
        log.info(
                "Deleted {} ended sessions, {} expired sign-in counters, {} unconfirmed registrations, {} old"
                        + " invitations, {} expired share links, {} old keys of requests, {} old names and"
                        + " notes in calendars and {} old messages",
                endedSessions,
                endedLocks,
                unconfirmed,
                unanswered,
                expiredShares,
                oldKeys,
                oldContacts,
                oldMessages);
    }
}
