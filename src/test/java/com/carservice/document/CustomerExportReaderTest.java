package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;

class CustomerExportReaderTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final int MOST_ROWS = 10_000;
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);

    private final CustomerRepository customers = mock();
    private final CustomerExportRepository rows = mock();
    private final ShopRepository shops = mock();
    private final AuditLog auditLog = mock();
    private final CustomerExportReader reader =
            new CustomerExportReader(customers, rows, shops, auditLog, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeACustomer() {
        when(customers.findById(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));
    }

    /** It is in the memory as a whole, and the memory belongs to all shops. */
    @Test
    void refusesWhatWouldBeTooMuch() {
        var file = new ExportedAttachmentResponse(UUID.randomUUID(), null, "a.jpg", "image/jpeg", 1, NOW);
        when(rows.findAttachments(CUSTOMER, Limit.of(MOST_ROWS + 1)))
                .thenReturn(Collections.nCopies(MOST_ROWS + 1, file));

        assertRefused(ErrorCode.EXPORT_TOO_LARGE, CUSTOMER);
    }

    @Test
    void doesNotFindACustomerWhoIsNotInTheShop() {
        assertRefused(ErrorCode.CUSTOMER_NOT_FOUND, UUID.randomUUID());
    }

    @Test
    void logsWhoHasTakenTheDataOut() {
        reader.log(ME, CUSTOMER);

        verify(auditLog).record(ME.userId(), AuditAction.EXPORTED, AuditSubject.CUSTOMER, CUSTOMER);
    }

    private void assertRefused(ErrorCode code, UUID customer) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> reader.read(ME.shopId(), customer))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
