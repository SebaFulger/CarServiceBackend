package com.carservice.auth;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.erasure.ShopClosed;
import com.carservice.legal.TermsService;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.Credentials;
import com.carservice.user.CurrentUserResponse;
import com.carservice.user.User;
import com.carservice.user.UserLostAccess;
import com.carservice.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starts, renews and ends sessions (ADR 0002). The caller has already opened the shop's tenant scope.
 *
 * <p>Several of these can run at the same moment for one user, so each method first locks the row that decides, and
 * only then reads what it acts on.
 */
@Service
class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);

    private final UserSessionRepository sessions;
    private final RefreshTokenRepository tokens;
    private final AccountLinkRepository links;
    private final UserRepository users;
    private final ShopRepository shops;
    private final TermsService terms;
    private final AccessTokens accessTokens;
    private final EmailQueue emails;
    private final AuditLog auditLog;
    private final SessionProperties settings;
    private final Clock clock;

    SessionService(
            UserSessionRepository sessions,
            RefreshTokenRepository tokens,
            AccountLinkRepository links,
            UserRepository users,
            ShopRepository shops,
            TermsService terms,
            AccessTokens accessTokens,
            EmailQueue emails,
            AuditLog auditLog,
            SessionProperties settings,
            Clock clock) {
        this.sessions = sessions;
        this.tokens = tokens;
        this.links = links;
        this.users = users;
        this.shops = shops;
        this.terms = terms;
        this.accessTokens = accessTokens;
        this.emails = emails;
        this.auditLog = auditLog;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * Signs in someone whose password was just checked. That took a while and happened outside this transaction, so
     * the password may have changed since. The locks keep it from changing, and the shop from closing, until the session
     * exists.
     */
    @Transactional
    IssuedSession start(Credentials proven, SessionClient client) {
        Shop shop = shops.findAndLockShared(proven.shopId())
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS));
        User user = users.findAndLockShared(proven.userId())
                .filter(found -> found.getPasswordHash().equals(proven.passwordHash()))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS));
        if (!user.isActive()) {
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
        }
        if (shop.getErasedAfter().isPresent()) {
            throw new ApiException(ErrorCode.SHOP_CLOSED);
        }
        if (!shop.isActive()) {
            throw new ApiException(ErrorCode.SHOP_SUSPENDED);
        }
        Instant now = clock.instant();
        UserSession session = sessions.save(new UserSession(user.getId(), client, now, now.plus(settings.maxAge())));
        auditLog.record(user.getId(), AuditAction.SIGNED_IN, AuditSubject.USER, user.getId());
        return issue(session, null, user, shop, now);
    }

    /**
     * Exchanges a refresh token for the next one. A token that was exchanged before has probably been stolen, so its
     * session ends. That has to be committed even though the answer is a refusal, hence no rollback.
     */
    @Transactional(noRollbackFor = ApiException.class)
    IssuedSession exchange(String tokenHash, SessionClient client) {
        Instant now = clock.instant();
        UserSession session = tokens.findSessionId(tokenHash)
                .flatMap(sessions::findAndLock)
                .filter(found -> found.isOpen(now) && found.belongsTo(client))
                .orElseThrow(SessionService::ended);
        User user = users.find(session.getUserId()).filter(User::isActive).orElseThrow(SessionService::ended);
        Shop shop = shops.findById(session.getShopId()).filter(Shop::isActive).orElseThrow(SessionService::ended);

        RefreshToken presented = tokens.findByTokenHash(tokenHash).orElseThrow();
        if (presented.isCurrent()) {
            if (presented.isExpired(now)) {
                throw ended();
            }
            presented.use(now);
        } else {
            RefreshToken current = tokens.findCurrent(session.getId()).orElseThrow();
            if (!mayBeRetried(presented, current, client, now)) {
                session.revoke(now);
                log.warn("Ended session {} of user {}: an old refresh token came back", session.getId(), user.getId());
                throw ended();
            }
            // A session that nobody has used for too long stays over, also for whoever holds the token before.
            if (current.isExpired(now)) {
                throw ended();
            }
            current.retire(now);
        }
        // Hibernate would write the new token first, and the database allows only one current token per session.
        tokens.flush();
        return issue(session, presented.getId(), user, shop, now);
    }

    /**
     * The answer to a refresh can get lost, and then the same token comes again. A browser does that at once. A phone may
     * be in a cellar for hours, so there only the next refresh decides: from then on the token before is worthless, and
     * whoever comes with it ends the session (ADR 0016).
     */
    private boolean mayBeRetried(RefreshToken presented, RefreshToken current, SessionClient client, Instant now) {
        return presented.isParentOf(current)
                && (client == SessionClient.MOBILE || presented.wasUsedWithin(settings.refreshRetryWindow(), now));
    }

    /**
     * Any token of the session will do: after a lost response an old one is all the client has.
     *
     * @param meant the session the caller wants to end, or null for whichever the token belongs to
     * @return false if the token belongs to another session than the one that was meant, which then goes on
     */
    @Transactional
    boolean end(String tokenHash, SessionClient client, @Nullable UUID meant) {
        Optional<UUID> found = tokens.findSessionId(tokenHash);
        if (meant != null && found.isPresent() && !found.get().equals(meant)) {
            return false;
        }
        found.flatMap(sessions::findAndLock)
                .filter(session -> session.belongsTo(client))
                .ifPresent(session -> session.revoke(clock.instant()));
        return true;
    }

    /** Part of the transaction that takes the access away, which has already locked the user. Open links end as well. */
    @EventListener
    void endAll(UserLostAccess event) {
        links.deleteAll(event.userId());
        sessions.revokeAll(event.userId(), clock.instant());
    }

    /** Part of the transaction that closes the shop, which has already locked it. */
    @EventListener
    void endAll(ShopClosed event) {
        sessions.revokeAll(clock.instant());
    }

    /**
     * Stores a new password and ends every session but the one it was changed from. Open links end too: whoever asked
     * for them knew the old password, or reads the emails.
     *
     * @return false if the checked password is no longer the current one
     */
    @Transactional
    boolean replacePassword(SignedInUser me, String provenHash, String newHash) {
        Optional<User> user = users.findAndLock(me.userId())
                .filter(found -> found.getPasswordHash().equals(provenHash));
        user.ifPresent(found -> {
            found.changePassword(newHash);
            sessions.revokeOthers(me.userId(), me.sessionId(), clock.instant());
            links.deleteAll(me.userId());
            emails.forgetSentTo(found.getEmail());
            auditLog.record(me.userId(), AuditAction.PASSWORD_CHANGED, AuditSubject.USER, me.userId());
        });
        return user.isPresent();
    }

    /**
     * Links go a day later than they stop working. One that waits for its email gets a new hour when that is sent, and the
     * queue tries for a day.
     */
    @Transactional
    int deleteEnded() {
        links.deleteExpiredBefore(clock.instant().minus(Duration.ofDays(1)));
        return sessions.deleteEnded(clock.instant());
    }

    private IssuedSession issue(UserSession session, @Nullable UUID parentId, User user, Shop shop, Instant now) {
        ShopToken next = ShopToken.generate(shop.getId());
        Instant ifUnused = now.plus(settings.idleTimeout());
        Instant expiresAt = ifUnused.isBefore(session.getExpiresAt()) ? ifUnused : session.getExpiresAt();
        tokens.save(new RefreshToken(session.getId(), parentId, next.hash(), now, expiresAt));
        return new IssuedSession(
                session.getId(),
                accessTokens.issue(user.getId(), shop.getId(), session.getId()),
                accessTokens.lifetime(),
                next.text(),
                Duration.between(now, expiresAt),
                CurrentUserResponse.from(user, shop, terms.versionToAskFor(user.getRole())));
    }

    private static ApiException ended() {
        return new ApiException(ErrorCode.SESSION_ENDED);
    }
}
