package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.TenantScope;
import com.carservice.user.Credentials;
import com.carservice.user.Passwords;
import com.carservice.user.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** For callers without an access token: finds out which shop they belong to, then works inside its tenant scope. */
@Service
class SignInService {

    private final LoginThrottle throttle;
    private final UserRepository users;
    private final Passwords passwords;
    private final SessionService sessions;

    SignInService(LoginThrottle throttle, UserRepository users, Passwords passwords, SessionService sessions) {
        this.throttle = throttle;
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
    }

    IssuedSession signIn(LoginRequest request, SessionClient client) {
        throttle.countAttempt(request.email());
        Optional<Credentials> account = TenantScope.inSystem(() -> users.findCredentials(request.email()));
        String hash = account.map(Credentials::passwordHash).orElse(null);
        if (!passwords.matches(request.password(), hash)) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }
        throttle.clear(request.email());
        Credentials proven = account.orElseThrow();
        return TenantScope.inShop(proven.shopId(), () -> sessions.start(proven, client));
    }

    IssuedSession refresh(@Nullable String refreshToken, SessionClient client) {
        RefreshTokenValue token =
                RefreshTokenValue.parse(refreshToken).orElseThrow(() -> new ApiException(ErrorCode.SESSION_ENDED));
        return TenantScope.inShop(token.shopId(), () -> sessions.exchange(token.hash(), client));
    }

    /**
     * @param meant the session to end, or null for whichever the token belongs to
     * @return false if the token belongs to another session than the one that was meant, which then goes on
     */
    boolean signOut(@Nullable String refreshToken, SessionClient client, @Nullable UUID meant) {
        return RefreshTokenValue.parse(refreshToken)
                .map(token -> TenantScope.inShop(token.shopId(), () -> sessions.end(token.hash(), client, meant)))
                .orElse(true);
    }
}
