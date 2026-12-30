package com.carservice.auth;

import com.carservice.mail.Email;
import com.carservice.mail.EmailAuthor;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailText;
import com.carservice.mail.QueuedEmail;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.TenantScope;
import com.carservice.user.Accounts;
import com.carservice.user.Credentials;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** The link that sets a new password. An address without an account gets nothing. */
@Component
class PasswordResetEmail implements EmailAuthor {

    private final Accounts accounts;
    private final AccountLinkService links;
    private final ShopRepository shops;

    PasswordResetEmail(Accounts accounts, AccountLinkService links, ShopRepository shops) {
        this.accounts = accounts;
        this.links = links;
        this.shops = shops;
    }

    @Override
    public EmailKind kind() {
        return EmailKind.PASSWORD_RESET;
    }

    @Override
    public Optional<Email> write(QueuedEmail due) {
        return accounts.find(due.recipient())
                .flatMap(account -> TenantScope.inShop(account.shopId(), () -> writeTo(account, due.recipient())));
    }

    private Optional<Email> writeTo(Credentials account, String recipient) {
        return links.createForReset(account.userId(), recipient)
                .map(token -> new Email(
                        EmailText.RESET_PASSWORD,
                        shops.findById(account.shopId()).orElseThrow().getLanguage(),
                        Map.of("token", token.text())));
    }
}
