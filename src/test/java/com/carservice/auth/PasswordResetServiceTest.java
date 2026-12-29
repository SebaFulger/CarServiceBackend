package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.security.LoginThrottle;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailQueue;
import com.carservice.tenancy.ShopToken;
import com.carservice.user.Passwords;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PasswordResetServiceTest {

    private static final ShopToken TOKEN = ShopToken.generate(UUID.randomUUID());
    private static final ResetPasswordRequest REQUEST = new ResetPasswordRequest(TOKEN.text(), "o-parola-mai-buna");

    private final EmailQueue emails = mock();
    private final AccountLinkService links = mock();
    private final Passwords passwords = mock();
    private final LoginThrottle throttle = mock();
    private final PasswordResetService service = new PasswordResetService(emails, links, passwords, throttle);

    /** An answer that depended on the account would take a different time. */
    @Test
    void onlyNotesTheAddress() {
        service.request(new PasswordResetRequest("ANA@nord.test"));

        verify(emails).add(EmailKind.PASSWORD_RESET, "ana@nord.test", null, null);
        verifyNoInteractions(links, passwords, throttle);
    }

    @Test
    void storesTheNewPasswordAndLiftsTheLock() {
        when(passwords.hashNew("o-parola-mai-buna", "newPassword")).thenReturn("new-hash");
        when(links.resetPassword(TOKEN.hash(), "new-hash")).thenReturn("ana@nord.test");

        service.reset(REQUEST);

        verify(throttle).clear("ana@nord.test");
    }

    @Test
    void doesNotHashForALinkThatDoesNotWork() {
        doThrow(new ApiException(ErrorCode.LINK_NOT_VALID)).when(links).requireReset(TOKEN.hash());

        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> service.reset(REQUEST));

        verify(passwords, never()).hashNew(any(), any());
    }
}
