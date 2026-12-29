package com.carservice.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import com.carservice.tenancy.Role;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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
        when(users.save(any())).thenAnswer(call -> withId(call.getArgument(0)));
        when(invitations.save(any())).thenAnswer(call -> withId(call.getArgument(0)));
    }

    @Test
    void locksTheShopAndReplacesTheEarlierInvitationBeforeLookingAtTheTeam() {
        InvitationResponse invited = service.invite(ME, REQUEST);

        assertThat(invited.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
        var order = inOrder(shops, emails, invitations, users);
        order.verify(shops).findAndLock(ME.shopId());
        order.verify(emails).waitAfter(20, EmailKind.INVITATION, ME.shopId());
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
    void refusesOneTooManyAndSaysHowLongToWait() {
        when(emails.waitAfter(20, EmailKind.INVITATION, ME.shopId())).thenReturn(Optional.of(Duration.ofHours(3)));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.invite(ME, REQUEST))
                .satisfies(refusal -> {
                    assertThat(refusal.code()).isEqualTo(ErrorCode.RATE_LIMITED);
                    assertThat(refusal.retryAfter()).contains("10800");
                });
        verify(emails, never()).add(any(), any(), any(), any());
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
