package com.carservice.user;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.FieldErrorCode;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Hashes and checks passwords. Both are slow on purpose, so call them outside a transaction. */
@Component
public class Passwords {

    private final PasswordEncoder encoder;
    private final BreachedPasswords breached;
    private final String hashOfNobody;

    Passwords(PasswordEncoder encoder, BreachedPasswords breached) {
        this.encoder = encoder;
        this.breached = breached;
        this.hashOfNobody = encoder.encode(UUID.randomUUID().toString());
    }

    /**
     * The hash to store for a new password.
     *
     * @param field the name of the password in the request, for the answer if it has leaked
     */
    public String hashNew(String password, String field) {
        if (breached.contain(password)) {
            throw ApiException.invalidField(field, FieldErrorCode.BREACHED_PASSWORD);
        }
        return encoder.encode(password);
    }

    /**
     * Without a hash there is no account, and the answer is no. It takes just as long, so that nobody can tell from
     * the outside which emails have one.
     */
    public boolean matches(String password, @Nullable String hash) {
        boolean matches = encoder.matches(password, hash != null ? hash : hashOfNobody);
        // BCrypt also accepts a longer password that starts with the right 72 bytes.
        return matches && hash != null && FitsBcrypt.Validator.fits(password);
    }
}
