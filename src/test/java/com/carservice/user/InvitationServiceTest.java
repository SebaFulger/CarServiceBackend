package com.carservice.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.shop.ShopStatus;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class InvitationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final ShopToken TOKEN = ShopToken.generate(ME.shopId());
    private static final InviteUserRequest REQUEST = new InviteUserRequest("VLAD@nord.test", Role.MECHANIC);

    private final InvitationRepository invitations = mock();
    private final UserRepository users = mock();
    private final ShopRepository shops = mock();
    private final EmailQueue emails = mock();
    private final AuditLog auditLog = mock();
    private final InvitationService service = new InvitationService(
            invitations,
            users,
            shops,
            emails,
            auditLog,
            new InvitationProperties(20),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeShop() {
        Shop shop = new Shop(ME.shopId(), "Atelier Nord", Language.RO);
        when(shops.findAndLock(ME.shopId())).thenReturn(Optional.of(shop));
        when(shops.findById(ME.shopId())).thenReturn(Optional.of(shop));
        when(users.find(ME.userId())).thenReturn(Optional.of(new User("ana@nord.test", "Ana Pop", "hash", Role.OWNER)));
        when(users.save(any())).thenAnswer(call -> withId(call.getArgument(0)));
        when(invitations.save(any())).thenAnswer(call -> withId(call.getArgument(0)));
    }

    @Test
    void locksTheShopAndReplacesTheEarlierInvitationBeforeLookingAtTheTeam() {
        InvitationResponse invited = service.invite(ME, REQUEST);

        assertThat(invited.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
        var order = inOrder(shops, emails, invitations, users);
        order.verify(shops).findAndLock(ME.shopId());
        order.verify(emails).requireRoom(EmailKind.INVITATION, "vlad@nord.test", ME.shopId(), null, 20);
        order.verify(invitations).deleteByEmail("vlad@nord.test");
        order.verify(users).existsByEmail("vlad@nord.test");
        order.verify(emails).add(EmailKind.INVITATION, "vlad@nord.test", ME.shopId(), invited.id());
        verify(auditLog)
                .recordChange(
                        ME.userId(),
                        AuditAction.CREATED,
                        AuditSubject.INVITATION,
                        invited.id(),
                        null,
                        new InvitationDetails("vlad@nord.test", Role.MECHANIC));
    }

    @Test
    void leavesTheEarlierInvitationAloneWhenThereAreTooMany() {
        doThrow(ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, Duration.ofHours(3)))
                .when(emails)
                .requireRoom(EmailKind.INVITATION, "vlad@nord.test", ME.shopId(), null, 20);

        assertRefused(ErrorCode.RATE_LIMITED, () -> service.invite(ME, REQUEST));

        verify(invitations, never()).deleteByEmail(any());
        verify(emails, never()).add(any(), any(), any(), any());
    }

    /** Someone else took the role away while the request waited for the shop. */
    @Test
    void refusesSomeoneWhoIsNoLongerAnActiveOwner() {
        User demoted = new User("ana@nord.test", "Ana Pop", "hash", Role.MECHANIC);
        User deactivated = new User("ana@nord.test", "Ana Pop", "hash", Role.OWNER);
        deactivated.update("Ana Pop", Role.OWNER, false);

        when(users.find(ME.userId())).thenReturn(Optional.of(demoted), Optional.of(deactivated), Optional.empty());

        for (int i = 0; i < 3; i++) {
            assertRefused(ErrorCode.FORBIDDEN, () -> service.invite(ME, REQUEST));
        }
        verify(invitations, never()).save(any());
    }

    @Test
    void withdrawsEverythingSomeoneHasSentAndLogsEach() {
        UUID inviter = UUID.randomUUID();
        List<Invitation> sent = List.of(
                withId(new Invitation("vlad@nord.test", Role.MECHANIC, inviter, NOW, NOW)),
                withId(new Invitation("ana@acasa.test", Role.OWNER, inviter, NOW, NOW)));
        when(invitations.findAndLockAllBy(inviter)).thenReturn(sent);

        service.withdrawAllBy(inviter, ME);

        for (Invitation invitation : sent) {
            verify(invitations).delete(invitation);
            verify(auditLog)
                    .recordChange(
                            ME.userId(),
                            AuditAction.DELETED,
                            AuditSubject.INVITATION,
                            invitation.getId(),
                            invitation.details(),
                            null);
        }
    }

    @Test
    void takesNobodyInWhileTheShopIsSuspended() {
        store(NOW.plusSeconds(1));
        Shop suspended = new Shop(ME.shopId(), "Atelier Nord", Language.RO);
        ReflectionTestUtils.setField(suspended, "status", ShopStatus.SUSPENDED);
        when(shops.findById(ME.shopId())).thenReturn(Optional.of(suspended));

        assertRefused(ErrorCode.LINK_NOT_VALID, () -> service.lookUp(TOKEN));
        assertRefused(ErrorCode.LINK_NOT_VALID, () -> service.accept(TOKEN, "Vlad Câmpean", "hash"));
        verify(users, never()).save(any());
    }

    @Test
    void refusesAnAddressOfTheTeam() {
        when(users.existsByEmail("vlad@nord.test")).thenReturn(true);

        assertRefused(ErrorCode.EMAIL_TAKEN, () -> service.invite(ME, REQUEST));
        verify(emails, never()).add(any(), any(), any(), any());
    }

    @Test
    void createsTheColleagueWithTheRoleOfTheInvitation() {
        Invitation invitation = store(NOW.plusSeconds(1));

        service.accept(TOKEN, "Vlad Câmpean", "hash");

        var colleague = ArgumentCaptor.forClass(User.class);
        verify(users).save(colleague.capture());
        assertThat(colleague.getValue().profile())
                .isEqualTo(new UserProfile("Vlad Câmpean", "vlad@nord.test", Role.MECHANIC, true));
        verify(invitations).delete(invitation);
        verify(auditLog)
                .recordChange(any(), eq(AuditAction.INVITATION_ACCEPTED), eq(AuditSubject.USER), any(), any(), any());
    }

    @Test
    void refusesALinkFromTheMomentItExpires() {
        store(NOW);

        assertRefused(ErrorCode.LINK_NOT_VALID, () -> service.lookUp(TOKEN));
        assertRefused(ErrorCode.LINK_NOT_VALID, () -> service.accept(TOKEN, "Vlad Câmpean", "hash"));
        verify(users, never()).save(any());
    }

    @Test
    void hasNoTokenForAWithdrawnInvitation() {
        assertThat(service.giveToken(UUID.randomUUID())).isEmpty();
        assertRefused(ErrorCode.INVITATION_NOT_FOUND, () -> service.withdraw(ME, UUID.randomUUID()));
    }

    private Invitation store(Instant expiresAt) {
        var invitation = new Invitation("vlad@nord.test", Role.MECHANIC, ME.userId(), NOW, expiresAt);
        when(invitations.findByTokenHash(TOKEN.hash())).thenReturn(Optional.of(invitation));
        when(invitations.findAndLock(TOKEN.hash())).thenReturn(Optional.of(invitation));
        return invitation;
    }

    private static <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        return entity;
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
