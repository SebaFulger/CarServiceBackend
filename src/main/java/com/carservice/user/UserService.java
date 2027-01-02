package com.carservice.user;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.legal.TermsService;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The team of a shop. */
@Service
class UserService {

    private final UserRepository users;
    private final ShopRepository shops;
    private final TermsService terms;
    private final InvitationService invitations;
    private final EmailQueue emails;
    private final AuditLog auditLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    UserService(
            UserRepository users,
            ShopRepository shops,
            TermsService terms,
            InvitationService invitations,
            EmailQueue emails,
            AuditLog auditLog,
            ApplicationEventPublisher events,
            Clock clock) {
        this.users = users;
        this.shops = shops;
        this.terms = terms;
        this.invitations = invitations;
        this.emails = emails;
        this.auditLog = auditLog;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    CurrentUserResponse getCurrent(SignedInUser me) {
        return CurrentUserResponse.from(
                find(me.userId()), shops.findById(me.shopId()).orElseThrow(), terms.versionToAskFor(me.role()));
    }

    @Transactional
    CurrentUserResponse updateCurrent(SignedInUser me, UpdateCurrentUserRequest request) {
        User user = find(me.userId());
        user.requireVersion(request.version());
        UserProfile before = user.profile();
        user.rename(request.fullName());
        users.saveAndFlush(user);
        auditLog.recordChange(me.userId(), AuditAction.UPDATED, AuditSubject.USER, me.userId(), before, user.profile());
        return getCurrent(me);
    }

    @Transactional(readOnly = true)
    PageResponse<UserResponse> list(Pageable page) {
        return PageResponse.from(users.findAll(page).map(UserResponse::from));
    }

    @Transactional(readOnly = true)
    UserResponse get(UUID id) {
        return UserResponse.from(find(id));
    }

    @Transactional
    UserResponse update(SignedInUser me, UUID id, UpdateUserRequest request) {
        User user = findForTeamChange(me, id);
        user.requireVersion(request.version());
        UserProfile before = user.profile();
        user.update(request.fullName(), request.role(), request.active());
        users.saveAndFlush(user);
        requireActiveOwner();
        auditLog.recordChange(me.userId(), AuditAction.UPDATED, AuditSubject.USER, id, before, user.profile());
        if (!user.isActiveOwner()) {
            invitations.withdrawAllBy(id, me);
        }
        if (!user.isActive()) {
            emails.forgetSentTo(user.getEmail());
            events.publishEvent(new UserLostAccess(id));
        } else if (!user.canBeBooked()) {
            events.publishEvent(new UserCannotBeBooked(id));
        }
        return UserResponse.from(user);
    }

    @Transactional
    void remove(SignedInUser me, UUID id) {
        User user = findForTeamChange(me, id);
        user.remove(clock.instant());
        users.saveAndFlush(user);
        requireActiveOwner();
        auditLog.recordChange(me.userId(), AuditAction.DELETED, AuditSubject.USER, id, user.profile(), null);
        invitations.withdrawAllBy(id, me);
        emails.forgetSentTo(user.getEmail());
        events.publishEvent(new UserLostAccess(id));
    }

    /**
     * Two owners could demote each other at the same moment, each seeing the other still in place. So team changes
     * take turns: the shop is locked before the user is read.
     */
    private User findForTeamChange(SignedInUser me, UUID id) {
        shops.findAndLock(me.shopId()).orElseThrow();
        return users.findAndLock(id).orElseThrow(UserService::notFound);
    }

    /** Checked after the change, which is rolled back if nobody is left to run the shop. */
    private void requireActiveOwner() {
        if (users.countActiveOwners() == 0) {
            throw new ApiException(ErrorCode.LAST_OWNER);
        }
    }

    private User find(UUID id) {
        return users.find(id).orElseThrow(UserService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.USER_NOT_FOUND);
    }
}
