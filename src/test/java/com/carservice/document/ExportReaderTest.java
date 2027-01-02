package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;

class ExportReaderTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final Limit ONE_TOO_MANY = Limit.of(50_001);

    private final ExportRepository rows = mock();
    private final ShopRepository shops = mock();
    private final AuditLog auditLog = mock();
    private final ExportReader reader = new ExportReader(rows, shops, auditLog);

    @BeforeEach
    void openTheShop() {
        when(shops.findById(ME.shopId())).thenReturn(Optional.of(new Shop(ME.shopId(), "Nord", Language.EN)));
    }

    @Test
    void logsWhichFileSomebodyHasTaken() {
        when(rows.findCustomers(ONE_TOO_MANY)).thenReturn(rows(50_000));

        ExportStart start = reader.startCustomers(ME);

        assertThat(start.ids()).hasSize(50_000);
        assertThat(start.language()).isEqualTo(Language.EN);
        assertThat(start.zone().getId()).isEqualTo("Europe/Bucharest");
        verify(auditLog)
                .recordChange(
                        eq(ME.userId()),
                        eq(AuditAction.EXPORTED),
                        eq(AuditSubject.SHOP),
                        eq(ME.shopId()),
                        isNull(),
                        argThat(file -> file.toString().equals("ExportedFile[kind=CUSTOMERS]")));
    }

    @Test
    void refusesMoreThanFiftyThousandRowsAndLogsNothing() {
        when(rows.findVehicles(ONE_TOO_MANY)).thenReturn(rows(50_001));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> reader.startVehicles(ME))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.EXPORT_TOO_LARGE);
        verifyNoInteractions(auditLog);
    }

    @Test
    void refusesDaysInTheWrongOrder() {
        LocalDate day = LocalDate.of(2026, 1, 15);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> reader.startServiceRecords(ME, day, day.minusDays(1)))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        reader.startServiceRecords(ME, day, day);

        verify(rows).findServiceRecords(eq(day), eq(day), any());
    }

    private static List<UUID> rows(int count) {
        return Collections.nCopies(count, UUID.randomUUID());
    }
}
