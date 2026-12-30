package com.carservice.user;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Asks people to join the team. The caller has already opened the shop's tenant scope. */
@Service
public class InvitationService {

    /** The email says so too. */
    private static final Duration LIFETIME = Duration.ofDays(7);

    /** So that an owner sees who has not answered, and the address of someone who never joined does not stay for ever. */
    private static final Duration KEPT_AFTER_EXPIRY = Duration.ofDays(30);

    private final InvitationRepository invitations;
    private final UserRepository users;
    private final ShopRepository shops;
    private final EmailQueue emails;
    private final AuditLog auditLog;
    private final InvitationProperties limits;
    private final Clock clock;

    InvitationService(
            InvitationRepository invitations,
            UserRepository users,
            ShopRepository shops,
            EmailQueue emails,
            AuditLog auditLog,
            InvitationProperties limits,
            Clock clock) {
        this.invitations = invitations;
        this.users = users;
        this.shops = shops;
        this.emails = emails;
        this.auditLog = auditLog;
        this.limits = limits;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<InvitationResponse> list(Pageable page) {
        return PageResponse.from(invitations.findAll(page).map(InvitationResponse::from));
    }

    /**
     * Invitations of one shop take turns, or two at once would each be the last one of the day, or both be for one
     * address. An account in another shop is not mentioned: the email explains it to the person.
     */
    @Transactional
    InvitationResponse invite(SignedInUser me, InviteUserRequest request) {
        shops.findAndLock(me.shopId()).orElseThrow();
        requireStillOwner(me);
        emails.requireRoom(EmailKind.INVITATION, request.email(), me.shopId(), null, limits.perDay());
        // Before looking at the team, because an earlier invitation may be accepted at this moment.
        invitations.deleteByEmail(request.email());
        if (users.existsByEmail(request.email())) {
            throw ApiException.taken(ErrorCode.EMAIL_TAKEN, "email");
        }
        Instant now = clock.instant();
        Invitation invitation =
                invitations.save(new Invitation(request.email(), request.role(), me.userId(), now, now.plus(LIFETIME)));
        emails.add(EmailKind.INVITATION, request.email(), me.shopId(), invitation.getId());
        logChange(me, AuditAction.CREATED, invitation.getId(), null, invitation.details());
        return InvitationResponse.from(invitation);
    }

    @Transactional
    void withdraw(SignedInUser me, UUID id) {
        Invitation invitation =
                invitations.findAndLock(id).orElseThrow(() -> new ApiException(ErrorCode.INVITATION_NOT_FOUND));
        invitations.delete(invitation);
        logChange(me, AuditAction.DELETED, id, invitation.details(), null);
    }

    /**
     * For someone who is no longer an active owner: through an invitation to themselves they could come back. The caller
     * has locked the shop, so none can be added meanwhile.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void withdrawAllBy(UUID userId, SignedInUser me) {
        for (Invitation invitation : invitations.findAndLockAllBy(userId)) {
            invitations.delete(invitation);
            logChange(me, AuditAction.DELETED, invitation.getId(), invitation.details(), null);
        }
    }

    /** In every shop, if the caller has opened the system scope. */
    @Transactional
    public int deleteExpired() {
        return invitations.deleteExpiredBefore(clock.instant().minus(KEPT_AFTER_EXPIRY));
    }

    /** @return the token for the email, or empty if the invitation has been withdrawn or replaced in the meantime */
    @Transactional
    Optional<ShopToken> giveToken(UUID id) {
        return invitations.findAndLock(id).map(invitation -> {
            ShopToken token = ShopToken.generate(invitation.getShopId());
            invitation.giveToken(token.hash());
            return token;
        });
    }

    @Transactional(readOnly = true)
    InvitationPreviewResponse lookUp(ShopToken token) {
        Shop shop = requireActiveShop(token);
        Invitation invitation = requireOpen(invitations.findByTokenHash(token.hash()));
        return new InvitationPreviewResponse(shop.getName(), invitation.getEmail(), invitation.getRole());
    }

    /** Of two clicks at the same moment, the second waits for the lock and then finds nothing. */
    @Transactional
    void accept(ShopToken token, String fullName, String passwordHash) {
        requireActiveShop(token);
        Invitation invitation = requireOpen(invitations.findAndLock(token.hash()));
        invitations.delete(invitation);
        User colleague = users.save(new User(invitation.getEmail(), fullName, passwordHash, invitation.getRole()));
        emails.forgetSentTo(invitation.getEmail());
        auditLog.recordChange(
                colleague.getId(),
                AuditAction.INVITATION_ACCEPTED,
                AuditSubject.USER,
                colleague.getId(),
                null,
                colleague.profile());
    }

    /** Another owner may have ended these rights while this request waited for the shop. */
    private void requireStillOwner(SignedInUser me) {
        users.find(me.userId()).filter(User::isActiveOwner).orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN));
    }

    /** The link works again if the shop does. */
    private Shop requireActiveShop(ShopToken token) {
        return shops.findById(token.shopId()).filter(Shop::isActive).orElseThrow(InvitationService::notValid);
    }

    private Invitation requireOpen(Optional<Invitation> invitation) {
        return invitation.filter(found -> !found.isExpired(clock.instant())).orElseThrow(InvitationService::notValid);
    }

    private static ApiException notValid() {
        return new ApiException(ErrorCode.LINK_NOT_VALID);
    }

    private void logChange(
            SignedInUser me,
            AuditAction action,
            UUID id,
            @Nullable InvitationDetails before,
            @Nullable InvitationDetails after) {
        auditLog.recordChange(me.userId(), action, AuditSubject.INVITATION, id, before, after);
    }
}
