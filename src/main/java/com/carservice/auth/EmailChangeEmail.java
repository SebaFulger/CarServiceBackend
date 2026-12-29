package com.carservice.auth;

import com.carservice.common.Language;
import com.carservice.mail.Email;
import com.carservice.mail.EmailAuthor;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailText;
import com.carservice.mail.QueuedEmail;
import com.carservice.shop.ShopRepository;
import com.carservice.user.Accounts;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Asks the new address, or tells it that it has an account already. */
@Component
class EmailChangeEmail implements EmailAuthor {

    private final Accounts accounts;
    private final AccountLinkService links;
    private final ShopRepository shops;

    EmailChangeEmail(Accounts accounts, AccountLinkService links, ShopRepository shops) {
        this.accounts = accounts;
        this.links = links;
        this.shops = shops;
    }

    @Override
    public EmailKind kind() {
        return EmailKind.EMAIL_CHANGE;
    }

    @Override
    public Optional<Email> write(QueuedEmail due) {
        Language language = shops.findById(due.shopId()).orElseThrow().getLanguage();
        if (accounts.find(due.recipient()).isPresent()) {
            return Optional.of(new Email(EmailText.NEW_EMAIL_WITH_ACCOUNT, language, Map.of()));
        }
        return links.giveToken(due.reference())
                .map(token -> new Email(EmailText.CONFIRM_EMAIL, language, Map.of("token", token.text())));
    }
}
