package com.carservice.user;

import com.carservice.tenancy.TenantScope;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Finds out which shop someone belongs to, when only the email is known. The one place outside the nightly cleanup that
 * looks into every shop. No answer of the API may show what it found, unless a password proves who is asking.
 */
@Component
public class Accounts {

    private final UserRepository users;

    Accounts(UserRepository users) {
        this.users = users;
    }

    public Optional<Credentials> find(String email) {
        return TenantScope.inSystem(() -> users.findCredentials(email));
    }
}
