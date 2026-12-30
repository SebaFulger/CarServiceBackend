package com.carservice.erasure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.erasure.ErasureLimit.Refusal;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.OwnersToTell;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CustomerErasingServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final Refusal REFUSED = new Refusal(ErasureRefusal.VEHICLES_MOVED, Duration.ofHours(3));

    private final ProvenOwner provenOwner = mock();
    private final CustomerRepository customers = mock();
    private final CustomerErasureRepository counts = mock();
    private final Erasures erasures = mock();
    private final ErasureLimit limit = mock();
    private final OwnersToTell owners = mock();
    private final EmailQueue emails = mock();
    private final AuditLog auditLog = mock();
    private final CustomerErasingService service =
            new CustomerErasingService(provenOwner, customers, counts, erasures, limit, owners, emails, auditLog);

    @BeforeEach
    void proveTheOwner() {
        when(provenOwner.lockShop(ME, "hash")).thenReturn(Optional.of(mock(Shop.class)));
        when(limit.check(any(), any())).thenReturn(Optional.empty());
        when(owners.findEmails()).thenReturn(List.of("ana@nord.test", "dan@nord.test"));
    }

    @Test
    void saysHowMuchWouldGoOrThatThereIsNobody() {
        when(counts.count(CUSTOMER)).thenReturn(Optional.of(new ErasureSize(2, 3, 1)));
        assertThat(service.preview(ME, CUSTOMER)).isEqualTo(new CustomerErasureResponse(2, 3, 1, null));

        when(limit.check(ME.shopId(), CUSTOMER)).thenReturn(Optional.of(REFUSED));
        assertThat(service.preview(ME, CUSTOMER))
                .isEqualTo(new CustomerErasureResponse(2, 3, 1, ErasureRefusal.VEHICLES_MOVED));
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.preview(ME, UUID.randomUUID()))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);
    }

    @Test
    void erasesUnderBothLocksLogsWhoAskedForItAndTellsEveryOwner() {
        when(customers.findAndLock(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));

        assertThat(service.erase(ME, "hash", CUSTOMER)).isTrue();

        var order = inOrder(provenOwner, customers, limit, erasures);
        order.verify(provenOwner).lockShop(ME, "hash");
        order.verify(customers).findAndLock(CUSTOMER);
        order.verify(limit).check(ME.shopId(), CUSTOMER);
        order.verify(erasures).eraseCustomer(ME.shopId(), CUSTOMER);
        verify(auditLog).record(ME.userId(), AuditAction.ERASED, AuditSubject.CUSTOMER, CUSTOMER);
        verify(emails).add(EmailKind.CUSTOMER_ERASED, "ana@nord.test", ME.shopId(), null);
        verify(emails).add(EmailKind.CUSTOMER_ERASED, "dan@nord.test", ME.shopId(), null);
    }

    @Test
    void changesNothingIfThePasswordIsNoLongerTheOneThatWasChecked() {
        when(provenOwner.lockShop(ME, "older")).thenReturn(Optional.empty());

        assertThat(service.erase(ME, "older", CUSTOMER)).isFalse();

        verifyNoInteractions(customers, erasures, emails, auditLog);
    }

    @Test
    void refusesMoreThanAShopCanEraseInADayAndSaysWhenToComeBack() {
        when(customers.findAndLock(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));
        when(limit.check(ME.shopId(), CUSTOMER)).thenReturn(Optional.of(REFUSED));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.erase(ME, "hash", CUSTOMER))
                .satisfies(refusal -> {
                    assertThat(refusal.code()).isEqualTo(ErrorCode.RATE_LIMITED);
                    assertThat(refusal.retryAfter()).contains("10800");
                });

        verifyNoInteractions(erasures, emails, auditLog);
    }

    @Test
    void doesNothingForSomeoneWhoIsNotThere() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.erase(ME, "hash", CUSTOMER))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);
        assertThat(service.eraseAgain(ME.shopId(), CUSTOMER)).isFalse();

        verify(erasures, never()).eraseCustomer(any(), any());
        verifyNoInteractions(emails, auditLog);
    }

    @Test
    void repeatsAnErasureAsOneOfTheSystemWithoutALimitOrAnEmail() {
        when(customers.findAndLock(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));

        assertThat(service.eraseAgain(ME.shopId(), CUSTOMER)).isTrue();

        verify(erasures).eraseCustomer(ME.shopId(), CUSTOMER);
        verifyNoInteractions(limit);
        verify(auditLog).recordBySystem(AuditAction.ERASED, AuditSubject.CUSTOMER, CUSTOMER);
        verifyNoInteractions(emails);
    }
}
