package com.carservice.auth;

import com.carservice.common.Ids;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.UniqueRule;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.TenantScope;
import com.carservice.user.Accounts;
import com.carservice.user.Passwords;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
class RegistrationService {

    private final Registrations registrations;
    private final Accounts accounts;
    private final Passwords passwords;
    private final ShopRegistrar registrar;

    RegistrationService(Registrations registrations, Accounts accounts, Passwords passwords, ShopRegistrar registrar) {
        this.registrations = registrations;
        this.accounts = accounts;
        this.passwords = passwords;
        this.registrar = registrar;
    }

    /** Does the same work for every address. Whether it has an account is only looked up when the email is sent. */
    void request(RegisterRequest request) {
        registrar.keep(new Registration(Ids.next(), request.email(), request.language()));
    }

    RegistrationPreviewResponse lookUp(String linkToken) {
        return new RegistrationPreviewResponse(
                requireOpen(ShopToken.ofLink(linkToken)).email());
    }

    /** The token names the shop before it exists: the first owner is created inside its tenant scope. */
    void confirm(ConfirmRegistrationRequest request) {
        ShopToken token = ShopToken.ofLink(request.token());
        // Hashing is slow, and not done for a link that does not work.
        requireOpen(token);
        String passwordHash = passwords.hashNew(request.password(), "password");
        try {
            TenantScope.inShop(token.shopId(), () -> registrar.create(token.hash(), request, passwordHash));
        } catch (DataIntegrityViolationException e) {
            // Another link for the address was faster.
            throw UniqueRule.EMAIL.isBrokenBy(e) ? notValid() : e;
        }
    }

    /** Every link for an address works, whoever asked for it, until one of them has made the account. */
    private Registration requireOpen(ShopToken token) {
        return registrations
                .findOpen(token.hash())
                .filter(open -> accounts.find(open.email()).isEmpty())
                .orElseThrow(RegistrationService::notValid);
    }

    private static ApiException notValid() {
        return new ApiException(ErrorCode.LINK_NOT_VALID);
    }
}
