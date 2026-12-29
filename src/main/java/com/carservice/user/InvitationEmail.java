package com.carservice.user;

import com.carservice.mail.Email;
import com.carservice.mail.EmailAuthor;
import com.carservice.mail.EmailKind;
import com.carservice.mail.EmailText;
import com.carservice.mail.QueuedEmail;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** The link to join, or for an address with an account in another shop, why that does not work. */
@Component
class InvitationEmail implements EmailAuthor {

    private final Accounts accounts;
    private final InvitationService invitations;
    private final ShopRepository shops;

    InvitationEmail(Accounts accounts, InvitationService invitations, ShopRepository shops) {
        this.accounts = accounts;
        this.invitations = invitations;
        this.shops = shops;
    }

    @Override
    public EmailKind kind() {
        return EmailKind.INVITATION;
    }

    @Override
    public Optional<Email> write(QueuedEmail due) {
        Shop shop = shops.findById(due.shopId()).orElseThrow();
        if (accounts.find(due.recipient()).isPresent()) {
            return Optional.of(
                    new Email(EmailText.INVITATION_WITH_ACCOUNT, shop.getLanguage(), Map.of("shop", shop.getName())));
        }
        return invitations
                .giveToken(due.reference())
                .map(token -> new Email(
                        EmailText.INVITATION,
                        shop.getLanguage(),
                        Map.of("shop", shop.getName(), "token", token.text())));
    }
}
