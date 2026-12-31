package com.carservice.erasure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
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
import com.carservice.user.User;
import com.carservice.user.UserLostAccess;
import com.carservice.user.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(OutputCaptureExtension.class)
class AccountErasingServiceTest {

    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID ME = UUID.randomUUID();
    private static final String EMAIL = "ana@nord.test";
    private static final String HASH = "hash";

    private final ShopRepository shops = mock();
    private final UserRepository users = mock();
    private final Erasures erasures = mock();
    private final EmailQueue emails = mock();
    private final AuditLog auditLog = mock();
    private final ApplicationEventPublisher events = mock();
    private final AccountErasingService service =
            new AccountErasingService(new ProvenCaller(shops, users), shops, users, erasures, emails, auditLog, events);

    @ParameterizedTest
    @EnumSource
    void leavesTheWordsOfTheShopWhereTheNameWas(Role role) {
        SignedInUser me = signIn(role, Language.RO);
        when(users.countActiveOwners()).thenReturn(2L);
        when(users.findEmailsOfActiveOwners()).thenReturn(List.of("dan@nord.test"));

        assertThat(service.eraseOwn(me, HASH)).isTrue();

        var order = inOrder(shops, users, emails, events, erasures);
        order.verify(shops).findAndLock(SHOP);
        order.verify(users).findAndLock(ME);
        order.verify(emails).forgetPerson(ME, EMAIL);
        order.verify(events).publishEvent(new UserLostAccess(ME));
        order.verify(erasures).eraseUser(SHOP, ME, "Cont șters");
        order.verify(users).findEmailsOfActiveOwners();
        order.verify(emails).add(EmailKind.ACCOUNT_DELETED, "dan@nord.test", SHOP, null);
        verify(auditLog).record(ME, AuditAction.ERASED, AuditSubject.USER, ME);
    }

    @Test
    void leadsTheLastOwnerToClosingTheShop() {
        SignedInUser me = signIn(Role.OWNER, Language.RO);
        when(users.countActiveOwners()).thenReturn(1L);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.eraseOwn(me, HASH))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LAST_OWNER);

        verifyNoInteractions(erasures, emails, auditLog);
    }

    @Test
    void doesNotKeepAMechanicBecauseThereIsOneOwner() {
        SignedInUser me = signIn(Role.MECHANIC, Language.EN);
        when(users.countActiveOwners()).thenReturn(1L);

        assertThat(service.eraseOwn(me, HASH)).isTrue();

        verify(erasures).eraseUser(SHOP, ME, "Deleted account");
    }

    @Test
    void changesNothingIfThePasswordIsNoLongerTheOneThatWasChecked() {
        SignedInUser me = signIn(Role.MECHANIC, Language.RO);

        assertThat(service.eraseOwn(me, "older")).isFalse();

        verifyNoInteractions(erasures, emails, auditLog);
    }

    /** Whoever has asked to be erased is, and somebody has to look after the shop. */
    @Test
    void erasesAgainEvenIfTheBackupIsFromATimeWithoutAnotherOwner(CapturedOutput log) {
        signIn(Role.OWNER, Language.RO);

        assertThat(service.eraseAgain(SHOP, ME)).isTrue();

        verify(emails).forgetPerson(ME, EMAIL);
        verifyNoMoreInteractions(emails);
        verify(erasures).eraseUser(SHOP, ME, "Cont șters");
        verify(auditLog).recordBySystem(AuditAction.ERASED, AuditSubject.USER, ME);
        assertThat(log).contains("Shop " + SHOP + " has no owner any more").doesNotContain(EMAIL);
    }

    /** Of two instances one waits at the shop until the other has finished. */
    @Test
    void doesNotEraseAgainWhatSomebodyElseHasErasedByNow() {
        signIn(Role.MECHANIC, Language.RO);
        when(users.findIncludingFormer(ME))
                .thenReturn(Optional.of(new User(ME + "@deleted.invalid", "Cont șters", "-", Role.MECHANIC)));

        assertThat(service.eraseAgain(SHOP, ME)).isFalse();

        verifyNoInteractions(erasures, emails, auditLog);
    }

    private SignedInUser signIn(Role role, Language language) {
        var user = new User(EMAIL, "Ana Pop", HASH, role);
        when(shops.findAndLock(SHOP)).thenReturn(Optional.of(new Shop(SHOP, "Atelier Nord", language)));
        when(users.findAndLock(ME)).thenReturn(Optional.of(user));
        when(users.findIncludingFormer(ME)).thenReturn(Optional.of(user));
        return new SignedInUser(ME, SHOP, UUID.randomUUID(), role);
    }
}
