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
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.tenancy.ShopToken;
import com.carservice.user.Accounts;
import com.carservice.user.Credentials;
import com.carservice.user.Passwords;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

class RegistrationServiceTest {

    private static final ShopToken TOKEN = ShopToken.generate(UUID.randomUUID());
    private static final ConfirmRegistrationRequest CHOSEN = chosenBehind(TOKEN.text());

    private final Registrations registrations = mock();
    private final Accounts accounts = mock();
    private final Passwords passwords = mock();
    private final ShopRegistrar registrar = mock();
    private final RegistrationService service = new RegistrationService(registrations, accounts, passwords, registrar);

    @BeforeEach
    void storeRegistration() {
        when(registrations.findOpen(TOKEN.hash()))
                .thenReturn(Optional.of(new Registration(TOKEN.shopId(), "ana@nord.test", Language.EN)));
        when(passwords.hashNew("cheie-dinamometrica", "password")).thenReturn("hash");
    }

    @Test
    void keepsOnlyTheAddress() {
        service.request(new RegisterRequest("ANA@nord.test", Language.EN));

        var kept = ArgumentCaptor.forClass(Registration.class);
        verify(registrar).keep(kept.capture());
        assertThat(kept.getValue()).isEqualTo(new Registration(kept.getValue().id(), "ana@nord.test", Language.EN));
    }

    @Test
    void createsTheShopWithWhatWasChosenBehindTheLink() {
        assertThat(service.lookUp(TOKEN.text())).isEqualTo(new RegistrationPreviewResponse("ana@nord.test"));

        service.confirm(CHOSEN);

        verify(registrar).create(TOKEN.hash(), CHOSEN, "hash");
    }

    @Test
    void doesNotHashForALinkThatDoesNotWork() {
        String unknown = ShopToken.generate(UUID.randomUUID()).text();
        for (String link : new String[] {unknown, "nonsense"}) {
            assertNotValid(() -> service.lookUp(link));
            assertNotValid(() -> service.confirm(chosenBehind(link)));
        }
        verifyNoInteractions(passwords, registrar);
    }

    @Test
    void refusesEveryLinkOnceTheAddressHasAnAccount() {
        when(accounts.find("ana@nord.test"))
                .thenReturn(Optional.of(new Credentials(UUID.randomUUID(), UUID.randomUUID(), "hash")));

        assertNotValid(() -> service.lookUp(TOKEN.text()));
        assertNotValid(() -> service.confirm(CHOSEN));
        verifyNoInteractions(passwords, registrar);
    }

    @Test
    void createsNothingWithALeakedPassword() {
        when(passwords.hashNew("cheie-dinamometrica", "password"))
                .thenThrow(ApiException.invalidField("password", FieldErrorCode.BREACHED_PASSWORD));

        assertThatExceptionOfType(ApiException.class).isThrownBy(() -> service.confirm(CHOSEN));

        verify(registrar, never()).create(any(), any(), any());
    }

    /** Two links for one address, used at the same moment. */
    @Test
    void refusesTheSlowerOfTwoLinks() {
        doThrow(violationOf("uq_users_email")).when(registrar).create(any(), any(), any());

        assertNotValid(() -> service.confirm(CHOSEN));
    }

    @Test
    void doesNotHideAnyOtherViolation() {
        var bug = violationOf("fk_users_shop");
        doThrow(bug).when(registrar).create(any(), any(), any());

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> service.confirm(CHOSEN))
                .isSameAs(bug);
    }

    private static ConfirmRegistrationRequest chosenBehind(String token) {
        return new ConfirmRegistrationRequest(token, "Nord", "Ana Pop", "cheie-dinamometrica", Language.RO);
    }

    private static DataIntegrityViolationException violationOf(String constraint) {
        return new DataIntegrityViolationException(
                "conflict", new ConstraintViolationException("conflict", new SQLException(), constraint));
    }

    private static void assertNotValid(Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LINK_NOT_VALID);
    }
}
