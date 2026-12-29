package com.carservice.auth;

import com.carservice.common.Ids;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.UniqueRule;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.TenantScope;
import com.carservice.user.Passwords;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
class RegistrationService {

    private final Passwords passwords;
    private final ShopRegistrar registrar;

    RegistrationService(Passwords passwords, ShopRegistrar registrar) {
        this.passwords = passwords;
        this.registrar = registrar;
    }

    /** Does the same work for every address. Whether it has an account is only looked up when the email is sent. */
    void request(RegisterRequest request) {
        String passwordHash = passwords.hashNew(request.password(), "password");
        registrar.keep(new Registration(
                Ids.next(), request.email(), request.shopName(), request.fullName(), passwordHash, request.language()));
    }

    /** The token names the shop before it exists: the first owner is created inside its tenant scope. */
    void confirm(String linkToken) {
        ShopToken token = ShopToken.ofLink(linkToken);
        try {
            TenantScope.inShop(token.shopId(), () -> registrar.create(token.hash()));
        } catch (DataIntegrityViolationException e) {
            // The address has got an account in the meantime.
            throw UniqueRule.EMAIL.isBrokenBy(e) ? new ApiException(ErrorCode.LINK_NOT_VALID) : e;
        }
    }
}
