package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.erasure.CustomerErasingService;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CustomerErasureServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final EraseCustomerRequest REQUEST = new EraseCustomerRequest("current");

    private final CustomerRepository customers = mock();
    private final CurrentPassword currentPassword = mock();
    private final CustomerErasingService erasing = mock();
    private final CustomerErasureService service = new CustomerErasureService(customers, currentPassword, erasing);

    @BeforeEach
    void storeACustomer() {
        when(customers.findById(CUSTOMER)).thenReturn(Optional.of(mock(Customer.class)));
    }

    @Test
    void erasesOnceThePasswordIsProven() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword")).thenReturn("hash");
        when(erasing.erase(ME, "hash", CUSTOMER)).thenReturn(true);

        service.erase(ME, CUSTOMER, REQUEST);

        verify(erasing).erase(ME, "hash", CUSTOMER);
    }

    @Test
    void erasesNobodyAfterAWrongPassword() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword"))
                .thenThrow(CurrentPassword.wrong("currentPassword"));

        assertWrongPassword();

        verifyNoInteractions(erasing);
    }

    @Test
    void refusesWhenThePasswordChangedInTheMeantime() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword")).thenReturn("hash");

        assertWrongPassword();
    }

    /** So whoever has lost the answer and asks again does not use up an attempt. */
    @Test
    void doesNotLookAtThePasswordIfTheCustomerIsNotThere() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.erase(ME, UUID.randomUUID(), REQUEST))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);

        verifyNoInteractions(currentPassword, erasing);
    }

    private void assertWrongPassword() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.erase(ME, CUSTOMER, REQUEST))
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("currentPassword", FieldErrorCode.INCORRECT_PASSWORD)));
    }
}
