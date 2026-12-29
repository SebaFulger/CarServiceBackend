package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.UniqueRule;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import com.carservice.tenancy.TenantScope;
import com.carservice.user.User;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
class EmailChangeService {

    private final CurrentPassword currentPassword;
    private final AccountLinkService links;
    private final ShopRepository shops;

    EmailChangeService(CurrentPassword currentPassword, AccountLinkService links, ShopRepository shops) {
        this.currentPassword = currentPassword;
        this.links = links;
        this.shops = shops;
    }

    /** Does not tell whether the address has an account. Its owner learns that from the email. */
    void request(SignedInUser me, ChangeEmailRequest request) {
        String provenHash = currentPassword.prove(me.userId(), request.currentPassword(), "currentPassword");
        if (!links.requestNewEmail(me, provenHash, request.newEmail())) {
            throw CurrentPassword.wrong("currentPassword");
        }
    }

    EmailChangePreviewResponse lookUp(String linkToken) {
        ShopToken token = ShopToken.ofLink(linkToken);
        return TenantScope.inShop(token.shopId(), () -> {
            links.requireEmailChange(token.hash());
            return new EmailChangePreviewResponse(
                    shops.findById(token.shopId()).orElseThrow().getName());
        });
    }

    /**
     * The link only proves that someone reads the mailbox. The password proves that it is the owner of the account, or a
     * stranger could put his account into the mailbox of somebody else (ADR 0012).
     */
    void confirm(ConfirmEmailChangeRequest request) {
        ShopToken token = ShopToken.ofLink(request.token());
        try {
            TenantScope.inShop(token.shopId(), () -> {
                User user = links.requireEmailChange(token.hash());
                String provenHash = currentPassword.prove(user, request.password(), "password");
                links.changeEmail(token.hash(), provenHash);
            });
        } catch (DataIntegrityViolationException e) {
            // The address has got an account in the meantime.
            throw UniqueRule.EMAIL.isBrokenBy(e) ? new ApiException(ErrorCode.LINK_NOT_VALID) : e;
        }
    }
}
