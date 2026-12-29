package com.carservice.auth;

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
import com.carservice.tenancy.Role;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.test.util.ReflectionTestUtils;

class AccountLinkServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);
    private static final String HASH = "hash-of-the-token";

    private final AccountLinkRepository links = mock();
    private final UserRepository users = mock();
    private final ShopRepository shops = mock();
    private final UserSessionRepository sessions = mock();
    private final EmailQueue emails = mock();
    private final AuditLog auditLog = mock();
    private final AccountLinkService service = new AccountLinkService(
            links,
            users,
            shops,
            sessions,
            emails,
            auditLog,
            new EmailChangeProperties(10),
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final User user = new User("ana@nord.test", "Ana Pop", "old-hash", Role.MECHANIC);

    @BeforeEach
    void storeUser() {
        ReflectionTestUtils.setField(user, "id", ME.userId());
        ReflectionTestUtils.setField(user, "shopId", ME.shopId());
        when(shops.findAndLock(ME.shopId()))
                .thenReturn(Optional.of(new Shop(ME.shopId(), "Atelier Nord", Language.RO)));
        when(users.findAndLock(ME.userId())).thenReturn(Optional.of(user));
        when(links.save(any())).thenAnswer(call -> {
            AccountLink saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
            ReflectionTestUtils.setField(saved, "shopId", ME.shopId());
            return saved;
        });
    }

    @Test
    void replacesAnEarlierLinkAndStoresOnlyTheHashOfTheNewOne() {
        ShopToken token = service.createForReset(ME.userId()).orElseThrow();

        var order = inOrder(users, links);
        order.verify(users).findAndLock(ME.userId());
        order.verify(links).deleteOfKind(ME.userId(), AccountLinkKind.RESET_PASSWORD);
        order.verify(links).save(any());
        assertThat(token.shopId()).isEqualTo(ME.shopId());
    }

    @Test
    void makesNoLinkForSomeoneWhoHasLeft() {
        when(users.findAndLock(ME.userId())).thenReturn(Optional.empty());

        assertThat(service.createForReset(ME.userId())).isEmpty();
    }

    @Test
    void asksTheNewAddressAndChangesNothingYet() {
        assertThat(service.requestNewEmail(ME, "old-hash", "ana@sud.test")).isTrue();

        var order = inOrder(shops, emails);
        order.verify(shops).findAndLock(ME.shopId());
        order.verify(emails).requireRoom(EmailKind.EMAIL_CHANGE, "ana@sud.test", ME.shopId(), 10);
        order.verify(emails).add(eq(EmailKind.EMAIL_CHANGE), eq("ana@sud.test"), eq(ME.shopId()), any());
        assertThat(user.getEmail()).isEqualTo("ana@nord.test");
    }

    @Test
    void leavesTheEarlierLinkAloneWhenThereAreTooManyRequests() {
        doThrow(ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, Duration.ofHours(3)))
                .when(emails)
                .requireRoom(EmailKind.EMAIL_CHANGE, "ana@sud.test", ME.shopId(), 10);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.requestNewEmail(ME, "old-hash", "ana@sud.test"));

        verify(links, never()).deleteOfKind(any(), any());
        verify(emails, never()).add(any(), any(), any(), any());
    }

    @Test
    void refusesANewAddressIfThePasswordChangedAfterItWasChecked() {
        assertThat(service.requestNewEmail(ME, "older-hash", "ana@sud.test")).isFalse();

        verify(links, never()).save(any());
        verify(emails, never()).add(any(), any(), any(), any());
    }

    @Test
    void givesALinkOneHourFromTheMomentItIsSent() {
        var link = new AccountLink(ME.userId(), AccountLinkKind.CHANGE_EMAIL, "ana@sud.test", NOW, NOW);
        ReflectionTestUtils.setField(link, "shopId", ME.shopId());
        UUID id = UUID.randomUUID();
        when(links.findAndLock(id)).thenReturn(Optional.of(link));

        ShopToken token = service.giveToken(id).orElseThrow();

        assertThat(ReflectionTestUtils.getField(link, "tokenHash")).isEqualTo(token.hash());
        assertThat(ReflectionTestUtils.getField(link, "expiresAt")).isEqualTo(NOW.plus(Duration.ofHours(1)));
    }

    @Test
    void changesThePasswordEndsEverySessionAndUsesUpEveryLink() {
        store(AccountLinkKind.RESET_PASSWORD, null);

        assertThat(service.resetPassword(HASH, "new-hash")).isEqualTo("ana@nord.test");

        assertThat(user.getPasswordHash()).isEqualTo("new-hash");
        verify(sessions).revokeAll(ME.userId(), NOW);
        verify(links).deleteAll(ME.userId());
        verify(auditLog).record(ME.userId(), AuditAction.PASSWORD_CHANGED, AuditSubject.USER, ME.userId());
    }

    @Test
    void tellsTheOldAddressAboutTheNewOne() {
        store(AccountLinkKind.CHANGE_EMAIL, "ana@sud.test");

        service.changeEmail(HASH);

        assertThat(user.getEmail()).isEqualTo("ana@sud.test");
        verify(emails).add(EmailKind.EMAIL_CHANGED, "ana@nord.test", ME.shopId(), ME.userId());
        verify(links).deleteAll(ME.userId());
        verify(sessions, never()).revokeAll(any(), any());
    }

    /** It was there before the user was locked, and somebody else was faster. */
    @Test
    void refusesALinkThatIsGoneOnceTheUserIsLocked() {
        store(AccountLinkKind.RESET_PASSWORD, null);
        when(links.findByTokenHash(HASH)).thenReturn(Optional.empty());

        assertNotValid(() -> service.resetPassword(HASH, "new-hash"));

        assertThat(user.getPasswordHash()).isEqualTo("old-hash");
        verify(sessions, never()).revokeAll(any(), any());
    }

    @Test
    void refusesALinkOfTheOtherKindAndAnUnknownOne() {
        store(AccountLinkKind.CHANGE_EMAIL, "ana@sud.test");

        assertNotValid(() -> service.requireReset(HASH));
        assertNotValid(() -> service.resetPassword(HASH, "new-hash"));
        assertNotValid(() -> service.changeEmail("unknown"));
    }

    private void store(AccountLinkKind kind, String newEmail) {
        var link = new AccountLink(ME.userId(), kind, newEmail, NOW, NOW.plus(Duration.ofHours(1)));
        when(links.findUserId(HASH, kind, NOW)).thenReturn(Optional.of(ME.userId()));
        when(links.findByTokenHash(HASH)).thenReturn(Optional.of(link));
    }

    private static void assertNotValid(Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LINK_NOT_VALID);
    }
}
