package com.carservice.auth;

import com.carservice.mail.Email;
import com.carservice.mail.EmailAuthor;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailText;
import com.carservice.mail.QueuedEmail;
import com.carservice.tenancy.ShopToken;
import com.carservice.user.Accounts;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The link that creates the shop, or for an address with an account, that it has one. Says nothing of what was typed in
 * the form: anyone could use it to send a text of their own to anybody.
 */
@Component
class RegistrationEmail implements EmailAuthor {

    private final Registrations registrations;
    private final Accounts accounts;

    RegistrationEmail(Registrations registrations, Accounts accounts) {
        this.registrations = registrations;
        this.accounts = accounts;
    }

    @Override
    public EmailKind kind() {
        return EmailKind.REGISTRATION;
    }

    @Override
    public Optional<Email> write(QueuedEmail due) {
        return registrations.find(due.reference()).map(this::write);
    }

    private Email write(Registration registration) {
        if (accounts.find(registration.email()).isPresent()) {
            return new Email(EmailText.REGISTRATION_WITH_ACCOUNT, registration.language(), Map.of());
        }
        ShopToken token = ShopToken.generate(registration.id());
        registrations.giveLink(registration, token.hash());
        return new Email(EmailText.CONFIRM_REGISTRATION, registration.language(), Map.of("token", token.text()));
    }
}
