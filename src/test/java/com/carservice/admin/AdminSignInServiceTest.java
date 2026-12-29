package com.carservice.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.admin.AdminAccounts.Account;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.security.LoginThrottle;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class AdminSignInServiceTest {

    private static final String LONGEST = "ș".repeat(36);
    private static final Account ACCOUNT = new Account(UUID.randomUUID(), "hash");
    private static final AdminSessionResponse SESSION = new AdminSessionResponse("token", Instant.EPOCH);
    private static final String COUNTER = "platform admin dana@platform.test";

    private final AdminAccounts accounts = mock();
    private final LoginThrottle throttle = mock();
    private final PasswordEncoder passwords = mock();
    private AdminSignInService service;

    @BeforeEach
    void storeAnAdmin() {
        when(passwords.encode(anyString())).thenReturn("hash-of-nobody");
        when(passwords.matches(LONGEST, "hash")).thenReturn(true);
        when(accounts.find("dana@platform.test")).thenReturn(Optional.of(ACCOUNT));
        when(accounts.startSession(ACCOUNT)).thenReturn(Optional.of(SESSION));
        service = new AdminSignInService(accounts, throttle, passwords);
    }

    @Test
    void startsASessionAndForgetsTheWrongAttempts() {
        assertThat(service.signIn(new AdminSignInRequest("Dana@Platform.test", LONGEST)))
                .isEqualTo(SESSION);

        verify(throttle).countAttempt(COUNTER);
        verify(throttle).clear(COUNTER);
    }

    /** It checks a password in any case, or the time would tell. */
    @Test
    void refusesAnUnknownEmailLikeAWrongPassword() {
        assertRefused(ErrorCode.INVALID_CREDENTIALS, "nobody@platform.test", LONGEST);
        verify(passwords).matches(LONGEST, "hash-of-nobody");

        assertRefused(ErrorCode.INVALID_CREDENTIALS, "dana@platform.test", "wrong");
        verify(accounts, never()).startSession(any());
        verify(throttle, never()).clear(any());
    }

    /** BCrypt would ignore the end. */
    @Test
    void refusesALongerPasswordWithTheRightBeginning() {
        when(passwords.matches(LONGEST + "x", "hash")).thenReturn(true);

        assertRefused(ErrorCode.INVALID_CREDENTIALS, "dana@platform.test", LONGEST + "x");
    }

    @Test
    void refusesWhenThePasswordChangedInTheMeantime() {
        when(accounts.startSession(ACCOUNT)).thenReturn(Optional.empty());

        assertRefused(ErrorCode.INVALID_CREDENTIALS, "dana@platform.test", LONGEST);
    }

    @Test
    void looksAtNothingWhileTheEmailIsLocked() {
        doThrow(new ApiException(ErrorCode.TOO_MANY_ATTEMPTS)).when(throttle).countAttempt(COUNTER);

        assertRefused(ErrorCode.TOO_MANY_ATTEMPTS, "dana@platform.test", LONGEST);

        verify(accounts, never()).find(any());
    }

    private void assertRefused(ErrorCode code, String email, String password) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.signIn(new AdminSignInRequest(email, password)))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
