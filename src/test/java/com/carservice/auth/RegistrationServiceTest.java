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
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.legal.TermsService;
import com.carservice.support.BrokenConstraint;
import com.carservice.tenancy.ShopToken;
import com.carservice.user.Accounts;
import com.carservice.user.Credentials;
import com.carservice.user.Passwords;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
    private final TermsService terms = mock();
    private final FeatureSwitches switches = mock();
    private final RegistrationService service =
            new RegistrationService(registrations, accounts, passwords, registrar, terms, switches);

    @BeforeEach
    void storeRegistration() {
        when(switches.isOn(Feature.REGISTRATION)).thenReturn(true);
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

    /** Not even the link is looked at, so it works again afterwards. */
    @Test
    void refusesEverythingWhileNewShopsAreSwitchedOff() {
        when(switches.isOn(Feature.REGISTRATION)).thenReturn(false);

        for (Executable step : List.<Executable>of(
                () -> service.request(new RegisterRequest("ana@nord.test", Language.EN)),
                () -> service.lookUp(TOKEN.text()),
                () -> service.confirm(CHOSEN))) {
            assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(step::execute)
                    .extracting(ApiException::code)
                    .isEqualTo(ErrorCode.REGISTRATION_CLOSED);
        }

        verifyNoInteractions(registrations, accounts, registrar);
    }

    @Test
    void createsTheShopWithWhatWasChosenBehindTheLink() {
        assertThat(service.lookUp(TOKEN.text())).isEqualTo(new RegistrationPreviewResponse("ana@nord.test", null));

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
        doThrow(BrokenConstraint.named("uq_users_email")).when(registrar).create(any(), any(), any());

        assertNotValid(() -> service.confirm(CHOSEN));
    }

    @Test
    void doesNotHideAnyOtherViolation() {
        var bug = BrokenConstraint.named("fk_users_shop");
        doThrow(bug).when(registrar).create(any(), any(), any());

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> service.confirm(CHOSEN))
                .isSameAs(bug);
    }

    private static ConfirmRegistrationRequest chosenBehind(String token) {
        return new ConfirmRegistrationRequest(token, "Nord", "Ana Pop", "cheie-dinamometrica", Language.RO, null);
    }

    private static void assertNotValid(Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.LINK_NOT_VALID);
    }
}
