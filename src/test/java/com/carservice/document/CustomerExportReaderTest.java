package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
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
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;

class CustomerExportReaderTest {

    private static final int MOST_ROWS = 10_000;
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);

    private final CustomerRepository customers = mock();
    private final CustomerExportRepository rows = mock();
    private final ShopRepository shops = mock();
    private final AuditLog auditLog = mock();
    private final CustomerExportReader reader =
            new CustomerExportReader(customers, rows, mock(), mock(), mock(), shops, auditLog);

    @BeforeEach
    void storeACustomer() {
        when(customers.findById(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class, RETURNS_DEEP_STUBS)));
        when(shops.findById(ME.shopId())).thenReturn(Optional.of(new Shop(ME.shopId(), "Atelier Nord", Language.RO)));
    }

    @Test
    void refusesWhatWouldBeTooMuchAndLogsNothing() {
        when(rows.findAttachments(CUSTOMER, Limit.of(MOST_ROWS + 1)))
                .thenReturn(Collections.nCopies(MOST_ROWS + 1, UUID.randomUUID()));

        assertRefused(ErrorCode.EXPORT_TOO_LARGE, CUSTOMER);

        verifyNoInteractions(auditLog);
    }

    @Test
    void doesNotFindACustomerWhoIsNotInTheShop() {
        assertRefused(ErrorCode.CUSTOMER_NOT_FOUND, UUID.randomUUID());
    }

    @Test
    void logsWhoHasTakenTheDataOut() {
        assertThat(reader.start(ME, CUSTOMER).shopName()).isEqualTo("Atelier Nord");

        verify(auditLog).record(ME.userId(), AuditAction.EXPORTED, AuditSubject.CUSTOMER, CUSTOMER);
    }

    private void assertRefused(ErrorCode code, UUID customer) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> reader.start(ME, customer))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
