package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.erasure.AccountErasingService;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountDeletionServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.READ_ONLY);
    private static final DeleteOwnAccountRequest REQUEST = new DeleteOwnAccountRequest("current");

    private final CurrentPassword currentPassword = mock();
    private final AccountErasingService erasing = mock();
    private final AccountDeletionService service = new AccountDeletionService(currentPassword, erasing);

    @Test
    void erasesTheAccountOnceThePasswordIsProven() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword")).thenReturn("hash");
        when(erasing.eraseOwn(ME, "hash")).thenReturn(true);

        assertThatCode(() -> service.deleteOwn(ME, REQUEST)).doesNotThrowAnyException();
    }

    @Test
    void erasesNothingAfterAWrongPassword() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword"))
                .thenThrow(CurrentPassword.wrong("currentPassword"));

        assertRefused();

        verifyNoInteractions(erasing);
    }

    @Test
    void refusesWhenThePasswordChangedInTheMeantime() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword")).thenReturn("hash");

        assertRefused();
    }

    private void assertRefused() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.deleteOwn(ME, REQUEST))
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("currentPassword", FieldErrorCode.INCORRECT_PASSWORD)));
    }
}
