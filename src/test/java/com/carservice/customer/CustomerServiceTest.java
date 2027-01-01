package com.carservice.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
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
import com.carservice.requestkey.WithoutKeys;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

class CustomerServiceTest {

    private static final Instant FIRST_VISIT = Instant.parse("2026-03-02T08:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final UUID ID = UUID.randomUUID();
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);

    private final CustomerRepository customers = mock();
    private final AuditLog auditLog = mock();
    private final CustomerService service =
            new CustomerService(customers, WithoutKeys.requestKeys(), auditLog, Clock.fixed(NOW, ZoneOffset.UTC));
    private final Customer ana = new Customer(details("Ana Pop", true, false), FIRST_VISIT);

    @BeforeEach
    void storeCustomer() {
        identify(ana, ID);
        when(customers.findById(ID)).thenReturn(Optional.of(ana));
        when(customers.findAndLock(ID)).thenReturn(Optional.of(ana));
        when(customers.countVehicles(List.of(ID))).thenReturn(List.of(new OwnedVehicles(ID, 3)));
        when(customers.saveAndFlush(any())).thenAnswer(call -> {
            Customer saved = call.getArgument(0);
            identify(saved, saved.getId() == null ? UUID.randomUUID() : saved.getId());
            when(customers.findById(saved.getId())).thenReturn(Optional.of(saved));
            return saved;
        });
    }

    @Test
    void keepsTheTimeOfAConsentThatWasGivenBefore() {
        CustomerResponse changed = service.update(ME, ID, change("Ana Popescu", true, true));

        assertThat(changed.smsConsentAt()).isEqualTo(FIRST_VISIT);
        assertThat(changed.emailConsentAt()).isEqualTo(NOW);
        assertThat(changed.marketingConsentAt()).isNull();
    }

    @Test
    void startsAnewWhenAConsentIsGivenAgainAfterItWasTakenBack() {
        assertThat(service.update(ME, ID, change("Ana Pop", false, false)).smsConsentAt())
                .isNull();
        assertThat(service.update(ME, ID, change("Ana Pop", true, false)).smsConsentAt())
                .isEqualTo(NOW);
    }

    @Test
    void takesAConsentThatIsNotMentionedAsNo() {
        var onlyAName = new CreateCustomerRequest("Dan Rus", null, null, null, null, null, null, null, null);

        CustomerResponse created = service.create(ME, null, onlyAName);

        assertThat(created.smsConsentAt()).isNull();
        assertThat(created.emailConsentAt()).isNull();
        assertThat(created.marketingConsentAt()).isNull();
        assertThat(created.vehicleCount()).isZero();
    }

    @Test
    void archivesAndRestoresOnlyOnce() {
        CustomerResponse archived = service.archive(ME, ID);
        service.archive(ME, ID);

        assertThat(archived.archivedAt()).isEqualTo(NOW);
        assertThat(archived.vehicleCount()).isEqualTo(3);
        verify(auditLog).record(ME.userId(), AuditAction.ARCHIVED, AuditSubject.CUSTOMER, ID);

        assertThat(service.restore(ME, ID).archivedAt()).isNull();
        service.restore(ME, ID);
        verify(auditLog).record(ME.userId(), AuditAction.RESTORED, AuditSubject.CUSTOMER, ID);
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        ReflectionTestUtils.setField(ana, "version", 1);

        assertRefused(ErrorCode.STALE_VERSION, () -> service.update(ME, ID, change("Ana", true, true)));

        verify(customers, never()).saveAndFlush(any());
        verifyNoInteractions(auditLog);
    }

    @Test
    void doesNotFindACustomerWhoIsNotInTheShop() {
        UUID other = UUID.randomUUID();

        assertRefused(ErrorCode.CUSTOMER_NOT_FOUND, () -> service.get(other));
        assertRefused(ErrorCode.CUSTOMER_NOT_FOUND, () -> service.update(ME, other, change("Ana", true, true)));
        assertRefused(ErrorCode.CUSTOMER_NOT_FOUND, () -> service.archive(ME, other));
        assertRefused(ErrorCode.CUSTOMER_NOT_FOUND, () -> service.restore(ME, other));
    }

    @Test
    void countsTheVehiclesOfAWholePageAtOnce() {
        var withoutVehicle = new Customer(details("Dan Rus", false, false), NOW);
        UUID secondId = UUID.randomUUID();
        identify(withoutVehicle, secondId);
        when(customers.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ana, withoutVehicle)));
        when(customers.countVehicles(List.of(ID, secondId))).thenReturn(List.of(new OwnedVehicles(ID, 3)));

        assertThat(service.list(null, false, Pageable.ofSize(20)).items())
                .extracting(CustomerResponse::vehicleCount)
                .containsExactly(3, 0);
    }

    private static void identify(Customer customer, UUID id) {
        ReflectionTestUtils.setField(customer, "id", id);
        ReflectionTestUtils.setField(customer, "version", 0);
    }

    private static CustomerDetails details(String name, boolean sms, boolean email) {
        return new CustomerDetails(name, "0700 000 102", null, null, null, null, sms, email, false);
    }

    private static UpdateCustomerRequest change(String name, boolean sms, boolean email) {
        return new UpdateCustomerRequest(name, "0700 000 102", null, null, null, null, sms, email, null, 0);
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
