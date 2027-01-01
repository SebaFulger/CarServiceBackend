package com.carservice.auth;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.User;
import com.carservice.user.UserProfile;
import com.carservice.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes and uses the links that change an account. The caller has already opened the shop's tenant scope.
 *
 * <p>The user is always locked before the link, so that two clicks, a new link and a change of the password take turns.
 * Whichever comes first uses up every open link of the user: one that was sent before a password changed, or to an
 * address that is no longer theirs, must not work afterwards.
 */
@Service
class AccountLinkService {

    /** The emails say so too. */
    private static final Duration LIFETIME = Duration.ofHours(1);

    private final AccountLinkRepository links;
    private final UserRepository users;
    private final UserSessionRepository sessions;
    private final EmailQueue emails;
    private final AuditLog auditLog;
    private final EmailChangeProperties limits;
    private final Clock clock;

    AccountLinkService(
            AccountLinkRepository links,
            UserRepository users,
            UserSessionRepository sessions,
            EmailQueue emails,
            AuditLog auditLog,
            EmailChangeProperties limits,
            Clock clock) {
        this.links = links;
        this.users = users;
        this.sessions = sessions;
        this.emails = emails;
        this.auditLog = auditLog;
        this.limits = limits;
        this.clock = clock;
    }

    /**
     * @param recipient compared again now that nobody can change it: a link must not go to an address that the account has
     *     just given up
     * @return the token for the email, or empty if the user has left or has another address by now
     */
    @Transactional
    Optional<ShopToken> createForReset(UUID userId, String recipient) {
        return users.findAndLock(userId)
                .filter(user -> user.getEmail().equals(recipient))
                .map(user -> {
                    ShopToken token = ShopToken.generate(user.getShopId());
                    replace(userId, AccountLinkKind.RESET_PASSWORD, null).giveToken(token.hash(), expiry());
                    return token;
                });
    }

    /**
     * Notes the address that somebody wants to have, and that it has to be asked. Requests of one person take turns, or
     * two at once would each be the last one of the day.
     *
     * @return false if the checked password is no longer the current one
     */
    @Transactional
    boolean requestNewEmail(SignedInUser me, String provenHash, String newEmail) {
        Optional<User> user = users.findAndLock(me.userId())
                .filter(found -> found.getPasswordHash().equals(provenHash));
        user.ifPresent(found -> {
            emails.requireRoom(EmailKind.EMAIL_CHANGE, newEmail, me.shopId(), me.userId(), limits.perDay());
            replace(me.userId(), AccountLinkKind.CHANGE_EMAIL, newEmail);
            emails.add(EmailKind.EMAIL_CHANGE, newEmail, me.shopId(), me.userId());
        });
        return user.isPresent();
    }

    /** @return the token for the email, or empty if the user has used the link, or has asked for another address since */
    @Transactional
    Optional<ShopToken> createForNewEmail(UUID userId, String newEmail) {
        return links.findAndLock(userId, AccountLinkKind.CHANGE_EMAIL)
                .filter(link -> newEmail.equals(link.getNewEmail()))
                .map(link -> {
                    ShopToken token = ShopToken.generate(link.getShopId());
                    link.giveToken(token.hash(), expiry());
                    return token;
                });
    }

    /** Before the new password is hashed, which is slow. Whether the link still works then is checked again. */
    @Transactional(readOnly = true)
    void requireReset(String tokenHash) {
        findUserId(tokenHash, AccountLinkKind.RESET_PASSWORD);
    }

    /** @return whose email it would change */
    @Transactional(readOnly = true)
    User requireEmailChange(String tokenHash) {
        return users.find(findUserId(tokenHash, AccountLinkKind.CHANGE_EMAIL))
                .orElseThrow(AccountLinkService::notValid);
    }

    /** @return the email of the user, who has to sign in again everywhere */
    @Transactional
    String resetPassword(String tokenHash, String newPasswordHash) {
        User user = lockUserOf(tokenHash, AccountLinkKind.RESET_PASSWORD);
        useUp(user, tokenHash);
        user.changePassword(newPasswordHash);
        sessions.revokeAll(user.getId(), clock.instant());
        emails.forgetSentTo(user.getEmail());
        auditLog.record(user.getId(), AuditAction.PASSWORD_CHANGED, AuditSubject.USER, user.getId());
        return user.getEmail();
    }

    @Transactional
    void changeEmail(String tokenHash, String provenHash) {
        User user = lockUserOf(tokenHash, AccountLinkKind.CHANGE_EMAIL);
        if (!user.getPasswordHash().equals(provenHash)) {
            throw notValid();
        }
        UserProfile before = user.profile();
        user.changeEmail(useUp(user, tokenHash).getNewEmail());
        users.saveAndFlush(user);
        emails.forgetSentTo(before.email());
        emails.forgetSentTo(user.getEmail());
        emails.add(EmailKind.EMAIL_CHANGED, before.email(), user.getShopId(), user.getId());
        auditLog.recordChange(
                user.getId(), AuditAction.EMAIL_CHANGED, AuditSubject.USER, user.getId(), before, user.profile());
    }

    private AccountLink replace(UUID userId, AccountLinkKind kind, @Nullable String newEmail) {
        links.deleteOfKind(userId, kind);
        return links.save(new AccountLink(userId, kind, newEmail, clock.instant(), expiry()));
    }

    private User lockUserOf(String tokenHash, AccountLinkKind kind) {
        return users.findAndLock(findUserId(tokenHash, kind)).orElseThrow(AccountLinkService::notValid);
    }

    /** Now that the user is locked, a link that is still there is ours alone. */
    private AccountLink useUp(User user, String tokenHash) {
        AccountLink link = links.findByTokenHash(tokenHash).orElseThrow(AccountLinkService::notValid);
        links.deleteAll(user.getId());
        return link;
    }

    private UUID findUserId(String tokenHash, AccountLinkKind kind) {
        return links.findUserId(tokenHash, kind, clock.instant()).orElseThrow(AccountLinkService::notValid);
    }

    private Instant expiry() {
        return clock.instant().plus(LIFETIME);
    }

    private static ApiException notValid() {
        return new ApiException(ErrorCode.LINK_NOT_VALID);
    }
}
