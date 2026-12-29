package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.UniqueRule;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import com.carservice.tenancy.TenantScope;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
class EmailChangeService {

    private final CurrentPassword currentPassword;
    private final AccountLinkService links;

    EmailChangeService(CurrentPassword currentPassword, AccountLinkService links) {
        this.currentPassword = currentPassword;
        this.links = links;
    }

    /** Does not tell whether the address has an account. Its owner learns that from the email. */
    void request(SignedInUser me, ChangeEmailRequest request) {
        String provenHash = currentPassword.prove(me, request.currentPassword());
        if (!links.requestNewEmail(me, provenHash, request.newEmail())) {
            throw CurrentPassword.wrong();
        }
    }

    void confirm(String linkToken) {
        ShopToken token = ShopToken.ofLink(linkToken);
        try {
            TenantScope.inShop(token.shopId(), () -> links.changeEmail(token.hash()));
        } catch (DataIntegrityViolationException e) {
            // The address has got an account in the meantime.
            throw UniqueRule.EMAIL.isBrokenBy(e) ? new ApiException(ErrorCode.LINK_NOT_VALID) : e;
        }
    }
}
