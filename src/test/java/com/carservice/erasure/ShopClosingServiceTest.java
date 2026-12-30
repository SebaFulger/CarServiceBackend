package com.carservice.erasure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.OwnersToTell;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ShopClosingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);

    private final ShopRepository shops = mock();
    private final UserRepository users = mock();
    private final OwnersToTell owners = mock();
    private final EmailQueue emails = mock();
    private final AuditLog auditLog = mock();
    private final List<Object> events = new ArrayList<>();
    private final ShopClosingService service = new ShopClosingService(
            new ProvenCaller(shops, users),
            shops,
            owners,
            emails,
            auditLog,
            events::add,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final Shop shop = new Shop(ME.shopId(), "Atelier Nord", Language.RO);
    private final User user = new User("ana@nord.test", "Ana Pop", "hash", Role.OWNER);

    @BeforeEach
    void storeAShop() {
        when(shops.findAndLock(ME.shopId())).thenReturn(Optional.of(shop));
        when(users.findAndLock(ME.userId())).thenReturn(Optional.of(user));
        when(owners.findEmails()).thenReturn(List.of("ana@nord.test", "dan@nord.test"));
    }

    @Test
    void closesTheShopTellsEveryOwnerAndEndsTheSessions() {
        assertThat(service.close(ME, "hash")).contains(NOW.plus(Duration.ofDays(30)));

        assertThat(shop.isActive()).isFalse();
        verify(auditLog).record(ME.userId(), AuditAction.CLOSED, AuditSubject.SHOP, ME.shopId());
        verify(emails).add(EmailKind.SHOP_CLOSED, "ana@nord.test", ME.shopId(), null);
        verify(emails).add(EmailKind.SHOP_CLOSED, "dan@nord.test", ME.shopId(), null);
        assertThat(events).containsExactly(new ShopClosed());
        var order = inOrder(shops, users);
        order.verify(shops).findAndLock(ME.shopId());
        order.verify(users).findAndLock(ME.userId());
    }

    @Test
    void changesNothingIfThePasswordIsNoLongerTheOneThatWasChecked() {
        assertThat(service.close(ME, "older")).isEmpty();

        assertNothingChanged();
        assertThat(shop.isActive()).isTrue();
    }

    @Test
    void changesNothingForSomeoneWhoHasLostTheRoleOrTheAccount() {
        user.update("Ana Pop", Role.MECHANIC, true);
        assertRefused(ErrorCode.FORBIDDEN);

        user.update("Ana Pop", Role.OWNER, false);
        assertRefused(ErrorCode.UNAUTHENTICATED);

        when(users.findAndLock(ME.userId())).thenReturn(Optional.empty());
        assertRefused(ErrorCode.UNAUTHENTICATED);
        assertNothingChanged();
        assertThat(shop.isActive()).isTrue();
    }

    /** The date of the first closing stays, and nobody gets a second email. */
    @Test
    void closesAShopOnlyOnce() {
        service.close(ME, "hash");
        Mockito.clearInvocations(emails, auditLog);
        events.clear();

        assertRefused(ErrorCode.UNAUTHENTICATED);

        assertNothingChanged();
    }

    private void assertNothingChanged() {
        verifyNoInteractions(emails, auditLog);
        assertThat(events).isEmpty();
    }

    private void assertRefused(ErrorCode code) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.close(ME, "hash"))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
