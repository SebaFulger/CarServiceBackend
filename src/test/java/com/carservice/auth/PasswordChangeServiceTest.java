package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.security.LoginThrottle;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.Passwords;
import com.carservice.user.User;
import com.carservice.user.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PasswordChangeServiceTest {

    private static final String EMAIL = "ana@nord.test";
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);
    private static final ChangePasswordRequest REQUEST = new ChangePasswordRequest("current", "o-parola-mai-buna");

    private final UserRepository users = mock();
    private final LoginThrottle throttle = mock();
    private final Passwords passwords = mock();
    private final SessionService sessions = mock();
    private final PasswordChangeService service =
            new PasswordChangeService(new CurrentPassword(users, throttle, passwords), passwords, sessions);

    @BeforeEach
    void storeUser() {
        when(users.find(ME.userId())).thenReturn(Optional.of(new User(EMAIL, "Ana Pop", "old-hash", Role.MECHANIC)));
        when(passwords.hashNew("o-parola-mai-buna", "newPassword")).thenReturn("new-hash");
    }

    @Test
    void storesTheNewPassword() {
        when(passwords.matches("current", "old-hash")).thenReturn(true);
        when(sessions.replacePassword(ME, "old-hash", "new-hash")).thenReturn(true);

        service.change(ME, REQUEST);

        verify(sessions).replacePassword(ME, "old-hash", "new-hash");
        verify(throttle).clear(EMAIL);
    }

    @Test
    void countsAWrongCurrentPasswordTowardsTheSignInLock() {
        assertCurrentPasswordRefused();

        verify(throttle).countAttempt(EMAIL);
        verify(throttle, never()).clear(any());
        verify(sessions, never()).replacePassword(any(), any(), any());
    }

    @Test
    void refusesWhenThePasswordChangedSomewhereElseInTheMeantime() {
        when(passwords.matches("current", "old-hash")).thenReturn(true);
        when(sessions.replacePassword(ME, "old-hash", "new-hash")).thenReturn(false);

        assertCurrentPasswordRefused();
    }

    private void assertCurrentPasswordRefused() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.change(ME, REQUEST))
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("currentPassword", FieldErrorCode.INCORRECT_PASSWORD)));
    }
}
