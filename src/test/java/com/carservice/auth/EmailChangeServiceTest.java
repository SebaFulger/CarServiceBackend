package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import java.sql.SQLException;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class EmailChangeServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);
    private static final ChangeEmailRequest REQUEST = new ChangeEmailRequest("ANA@sud.test", "current");
    private static final ShopToken TOKEN = ShopToken.generate(ME.shopId());

    private final CurrentPassword currentPassword = mock();
    private final AccountLinkService links = mock();
    private final EmailChangeService service = new EmailChangeService(currentPassword, links);

    @Test
    void asksForTheAddressOnceThePasswordIsProven() {
        when(currentPassword.prove(ME, "current")).thenReturn("hash");
        when(links.requestNewEmail(ME, "hash", "ana@sud.test")).thenReturn(true);

        service.request(ME, REQUEST);

        verify(links).requestNewEmail(ME, "hash", "ana@sud.test");
    }

    @Test
    void asksForNothingAfterAWrongPassword() {
        when(currentPassword.prove(ME, "current")).thenThrow(CurrentPassword.wrong());

        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> service.request(ME, REQUEST));

        verify(links, never()).requestNewEmail(any(), any(), any());
    }

    @Test
    void refusesWhenThePasswordChangedInTheMeantime() {
        when(currentPassword.prove(ME, "current")).thenReturn("hash");

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.request(ME, REQUEST))
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("currentPassword", FieldErrorCode.INCORRECT_PASSWORD)));
    }

    @Test
    void doesNotSayThatTheAddressHasGotAnAccount() {
        doThrow(violationOf("uq_users_email")).when(links).changeEmail(TOKEN.hash());

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.confirm(TOKEN.text()))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LINK_NOT_VALID);
    }

    @Test
    void doesNotHideAnyOtherViolation() {
        var bug = violationOf("ck_users_email_lowercase");
        doThrow(bug).when(links).changeEmail(TOKEN.hash());

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> service.confirm(TOKEN.text()))
                .isSameAs(bug);
    }

    private static DataIntegrityViolationException violationOf(String constraint) {
        return new DataIntegrityViolationException(
                "conflict", new ConstraintViolationException("conflict", new SQLException(), constraint));
    }
}
