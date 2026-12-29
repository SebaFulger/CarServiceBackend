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
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerErasureServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final UUID CUSTOMER = UUID.randomUUID();

    private final CustomerRepository customers = mock();
    private final Erasures erasures = mock();
    private final AuditLog auditLog = mock();
    private final CustomerErasureService service = new CustomerErasureService(customers, erasures, auditLog);

    @Test
    void erasesUnderALockAndLogsWhoAskedForIt() {
        when(customers.findAndLock(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));

        service.erase(ME, CUSTOMER);

        var order = inOrder(customers, erasures);
        order.verify(customers).findAndLock(CUSTOMER);
        order.verify(erasures).eraseCustomer(ME.shopId(), CUSTOMER);
        verify(auditLog).record(ME.userId(), AuditAction.ERASED, AuditSubject.CUSTOMER, CUSTOMER);
    }

    @Test
    void doesNothingForSomeoneWhoIsNotThere() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.erase(ME, CUSTOMER))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);
        assertThat(service.eraseAgain(ME.shopId(), CUSTOMER)).isFalse();

        verifyNoInteractions(erasures, auditLog);
    }

    @Test
    void logsARepeatedErasureAsOneOfTheSystem() {
        when(customers.findAndLock(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));

        assertThat(service.eraseAgain(ME.shopId(), CUSTOMER)).isTrue();

        verify(erasures).eraseCustomer(ME.shopId(), CUSTOMER);
        verify(auditLog).recordBySystem(AuditAction.ERASED, AuditSubject.CUSTOMER, CUSTOMER);
    }
}
