package com.carservice.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.admin.AdminShops.State;
import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AdminShopServiceTest {

    private static final UUID SHOP = UUID.randomUUID();
    private static final State ACTIVE = new State(false, false, 3);
    private static final State SUSPENDED = new State(true, false, 3);
    private static final State MESSAGES_BLOCKED = new State(false, true, 3);
    private static final ChangeShopStateRequest REQUEST = new ChangeShopStateRequest("Trimite spam", 3);
    private static final AdminShopResponse ANSWER = new AdminShopResponse(
            SHOP, "Atelier Nord", ShopState.ACTIVE, Instant.EPOCH, null, null, 1, 0, 0, 0, 0, 0, 0, 0, 0, null, 4);

    private final AdminShops shops = mock();
    private final AuditLog auditLog = mock();
    private final AdminShopService service = new AdminShopService(shops, auditLog);

    @BeforeEach
    void answerWithTheShop() {
        when(shops.find(SHOP)).thenReturn(Optional.of(ANSWER));
    }

    @Test
    void suspendsAShopAndTellsItsOwnersWhy() {
        store(ACTIVE);

        assertThat(service.suspend(SHOP, REQUEST)).isEqualTo(ANSWER);

        verify(shops).suspend(SHOP);
        verify(auditLog).recordByPlatformAdmin(AuditAction.SUSPENDED, AuditSubject.SHOP, SHOP, "Trimite spam");
    }

    @Test
    void letsAShopBackInAndTellsItsOwnersWhy() {
        store(SUSPENDED);

        assertThat(service.reactivate(SHOP, REQUEST)).isEqualTo(ANSWER);

        verify(shops).reactivate(SHOP);
        verify(auditLog).recordByPlatformAdmin(AuditAction.REACTIVATED, AuditSubject.SHOP, SHOP, "Trimite spam");
    }

    @Test
    void stopsTheMessagesOfAShopAndLetsThemGoAgain() {
        store(ACTIVE);
        assertThat(service.blockMessages(SHOP, REQUEST)).isEqualTo(ANSWER);
        store(MESSAGES_BLOCKED);
        assertThat(service.allowMessages(SHOP, REQUEST)).isEqualTo(ANSWER);

        verify(shops).blockMessages(SHOP);
        verify(shops).allowMessages(SHOP);
        verify(auditLog).recordByPlatformAdmin(AuditAction.MESSAGES_BLOCKED, AuditSubject.SHOP, SHOP, "Trimite spam");
        verify(auditLog).recordByPlatformAdmin(AuditAction.MESSAGES_ALLOWED, AuditSubject.SHOP, SHOP, "Trimite spam");
    }

    /** A closed shop is suspended as well, and keeps its date. */
    @Test
    void changesNothingThatIsAlreadySo() {
        store(SUSPENDED);
        assertThat(service.suspend(SHOP, REQUEST)).isEqualTo(ANSWER);
        store(ACTIVE);
        assertThat(service.reactivate(SHOP, REQUEST)).isEqualTo(ANSWER);
        assertThat(service.allowMessages(SHOP, REQUEST)).isEqualTo(ANSWER);
        store(MESSAGES_BLOCKED);
        assertThat(service.blockMessages(SHOP, REQUEST)).isEqualTo(ANSWER);

        assertNothingChanged();
    }

    @Test
    void refusesAnOldVersionAndAShopThatIsGone() {
        store(new State(false, false, 4));
        assertRefused(ErrorCode.STALE_VERSION);

        when(shops.findAndLock(SHOP)).thenReturn(Optional.empty());
        assertRefused(ErrorCode.SHOP_NOT_FOUND);
        assertNothingChanged();
    }

    @Test
    void showsAShopOrSaysThatThereIsNone() {
        assertThat(service.get(SHOP)).isEqualTo(ANSWER);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.get(UUID.randomUUID()))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.SHOP_NOT_FOUND);
    }

    private void store(State state) {
        when(shops.findAndLock(SHOP)).thenReturn(Optional.of(state));
    }

    private void assertNothingChanged() {
        verify(shops, never()).suspend(any());
        verify(shops, never()).reactivate(any());
        verify(shops, never()).blockMessages(any());
        verify(shops, never()).allowMessages(any());
        verifyNoInteractions(auditLog);
    }

    private void assertRefused(ErrorCode code) {
        for (var change : List.<BiFunction<UUID, ChangeShopStateRequest, AdminShopResponse>>of(
                service::suspend, service::reactivate, service::blockMessages, service::allowMessages)) {
            assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> change.apply(SHOP, REQUEST))
                    .extracting(ApiException::code)
                    .isEqualTo(code);
        }
    }
}
