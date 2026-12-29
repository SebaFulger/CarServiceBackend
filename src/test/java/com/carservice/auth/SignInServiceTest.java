package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.security.LoginThrottle;
import com.carservice.user.Accounts;
import com.carservice.user.Credentials;
import com.carservice.user.Passwords;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SignInServiceTest {

    private static final String EMAIL = "ana@nord.test";
    private static final Credentials ACCOUNT = new Credentials(UUID.randomUUID(), UUID.randomUUID(), "stored-hash");

    private final LoginThrottle throttle = mock();
    private final Accounts accounts = mock();
    private final Passwords passwords = mock();
    private final SessionService sessions = mock();
    private final SignInService service = new SignInService(throttle, accounts, passwords, sessions);

    @Test
    void startsASessionAndForgetsEarlierMistakes() {
        IssuedSession started = mock();
        when(accounts.find(EMAIL)).thenReturn(Optional.of(ACCOUNT));
        when(passwords.matches("right", "stored-hash")).thenReturn(true);
        when(sessions.start(ACCOUNT, SessionClient.WEB)).thenReturn(started);

        assertThat(service.signIn(new LoginRequest("ANA@nord.test", "right"), SessionClient.WEB))
                .isSameAs(started);
        verify(throttle).clear(EMAIL);
    }

    @Test
    void keepsCountingAfterAWrongPassword() {
        when(accounts.find(EMAIL)).thenReturn(Optional.of(ACCOUNT));

        assertRefused(ErrorCode.INVALID_CREDENTIALS, "wrong");
        verify(throttle).countAttempt(EMAIL);
        verify(throttle, never()).clear(anyString());
    }

    @Test
    void checksAPasswordEvenWithoutAnAccount() {
        when(accounts.find(EMAIL)).thenReturn(Optional.empty());

        assertRefused(ErrorCode.INVALID_CREDENTIALS, "anything");
        verify(passwords).matches("anything", null);
    }

    @Test
    void doesNotLookAtThePasswordWhileTheEmailIsLocked() {
        doThrow(ApiException.tryAgainAfter(ErrorCode.TOO_MANY_ATTEMPTS, Duration.ofMinutes(15)))
                .when(throttle)
                .countAttempt(EMAIL);

        assertRefused(ErrorCode.TOO_MANY_ATTEMPTS, "right");
        verify(passwords, never()).matches(any(), any());
    }

    @Test
    void refusesARefreshTokenItCannotRead() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.refresh("nonsense", SessionClient.WEB))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.SESSION_ENDED);
    }

    private void assertRefused(ErrorCode code, String password) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.signIn(new LoginRequest(EMAIL, password), SessionClient.WEB))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
