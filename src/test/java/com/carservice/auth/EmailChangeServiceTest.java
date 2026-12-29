package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.User;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.stubbing.OngoingStubbing;
import org.springframework.dao.DataIntegrityViolationException;

class EmailChangeServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);
    private static final ChangeEmailRequest REQUEST = new ChangeEmailRequest("ANA@sud.test", "current");
    private static final User ANA = new User("ana@nord.test", "Ana Pop", "hash", Role.MECHANIC);
    private static final ShopToken TOKEN = ShopToken.generate(ME.shopId());

    private static final ConfirmEmailChangeRequest CONFIRMATION =
            new ConfirmEmailChangeRequest(TOKEN.text(), "current");

    private final CurrentPassword currentPassword = mock();
    private final AccountLinkService links = mock();
    private final ShopRepository shops = mock();
    private final EmailChangeService service = new EmailChangeService(currentPassword, links, shops);

    @Test
    void asksForTheAddressOnceThePasswordIsProven() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword")).thenReturn("hash");
        when(links.requestNewEmail(ME, "hash", "ana@sud.test")).thenReturn(true);

        service.request(ME, REQUEST);

        verify(links).requestNewEmail(ME, "hash", "ana@sud.test");
    }

    @Test
    void asksForNothingAfterAWrongPassword() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword"))
                .thenThrow(CurrentPassword.wrong("currentPassword"));

        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> service.request(ME, REQUEST));

        verify(links, never()).requestNewEmail(any(), any(), any());
    }

    @Test
    void refusesWhenThePasswordChangedInTheMeantime() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword")).thenReturn("hash");

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.request(ME, REQUEST))
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("currentPassword", FieldErrorCode.INCORRECT_PASSWORD)));
    }

    @Test
    void saysWhichShopTheAccountBelongsTo() {
        when(shops.findById(ME.shopId())).thenReturn(Optional.of(new Shop(ME.shopId(), "Atelier Nord", Language.RO)));

        assertThat(service.lookUp(TOKEN.text())).isEqualTo(new EmailChangePreviewResponse("Atelier Nord"));

        when(links.requireEmailChange(TOKEN.hash())).thenThrow(new ApiException(ErrorCode.LINK_NOT_VALID));
        assertRefused(() -> service.lookUp(TOKEN.text()));
    }

    /** Whoever reads the mailbox must not become the owner of a stranger's account. */
    @Test
    void changesNothingWithoutThePasswordOfTheAccount() {
        prove().thenThrow(CurrentPassword.wrong("password"));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.confirm(CONFIRMATION))
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("password", FieldErrorCode.INCORRECT_PASSWORD)));

        verify(links, never()).changeEmail(any(), any());
    }

    /** Otherwise anyone could lock an account with links that do not work. */
    @Test
    void countsNoAttemptForALinkThatDoesNotWork() {
        when(links.requireEmailChange(TOKEN.hash())).thenThrow(new ApiException(ErrorCode.LINK_NOT_VALID));

        assertRefused(() -> service.confirm(CONFIRMATION));

        verifyNoInteractions(currentPassword);
    }

    @Test
    void doesNotSayThatTheAddressHasGotAnAccount() {
        prove().thenReturn("hash");
        doThrow(violationOf("uq_users_email")).when(links).changeEmail(TOKEN.hash(), "hash");

        assertRefused(() -> service.confirm(CONFIRMATION));
    }

    @Test
    void doesNotHideAnyOtherViolation() {
        var bug = violationOf("ck_users_email_lowercase");
        prove().thenReturn("hash");
        doThrow(bug).when(links).changeEmail(TOKEN.hash(), "hash");

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> service.confirm(CONFIRMATION))
                .isSameAs(bug);
    }

    private OngoingStubbing<String> prove() {
        when(links.requireEmailChange(TOKEN.hash())).thenReturn(ANA);
        return when(currentPassword.prove(ANA, "current", "password"));
    }

    private static void assertRefused(Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LINK_NOT_VALID);
    }

    private static DataIntegrityViolationException violationOf(String constraint) {
        return new DataIntegrityViolationException(
                "conflict", new ConstraintViolationException("conflict", new SQLException(), constraint));
    }
}
