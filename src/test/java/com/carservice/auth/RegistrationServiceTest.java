package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.ShopToken;
import com.carservice.user.Passwords;
import java.sql.SQLException;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

class RegistrationServiceTest {

    private static final ShopToken TOKEN = ShopToken.generate(UUID.randomUUID());

    private final Passwords passwords = mock();
    private final ShopRegistrar registrar = mock();
    private final RegistrationService service = new RegistrationService(passwords, registrar);

    @Test
    void keepsTheRequestWithAHashOfThePassword() {
        when(passwords.hashNew("cheie-dinamometrica", "password")).thenReturn("hash");

        service.request(new RegisterRequest("Nord", "Ana Pop", "ANA@nord.test", "cheie-dinamometrica", Language.EN));

        var kept = ArgumentCaptor.forClass(Registration.class);
        verify(registrar).keep(kept.capture());
        assertThat(kept.getValue())
                .usingRecursiveComparison()
                .ignoringFields("id")
                .isEqualTo(new Registration(null, "ana@nord.test", "Nord", "Ana Pop", "hash", Language.EN));
    }

    @Test
    void looksForTheHashOfTheToken() {
        service.confirm(TOKEN.text());

        verify(registrar).create(TOKEN.hash());
    }

    @Test
    void refusesWhatIsNotAToken() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.confirm("nonsense"))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LINK_NOT_VALID);
        verify(registrar, never()).create(any());
    }

    @Test
    void doesNotSayThatTheAddressHasGotAnAccount() {
        doThrow(violationOf("uq_users_email")).when(registrar).create(any());

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.confirm(TOKEN.text()))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LINK_NOT_VALID);
    }

    @Test
    void doesNotHideAnyOtherViolation() {
        var bug = violationOf("fk_users_shop");
        doThrow(bug).when(registrar).create(any());

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> service.confirm(TOKEN.text()))
                .isSameAs(bug);
    }

    private static DataIntegrityViolationException violationOf(String constraint) {
        return new DataIntegrityViolationException(
                "conflict", new ConstraintViolationException("conflict", new SQLException(), constraint));
    }
}
