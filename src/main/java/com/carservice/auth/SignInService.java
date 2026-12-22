package com.carservice.auth;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.TenantScope;
import com.carservice.user.Credentials;
import com.carservice.user.Passwords;
import com.carservice.user.UserRepository;
import java.util.Optional;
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

    void signOut(@Nullable String refreshToken, SessionClient client) {
        RefreshTokenValue.parse(refreshToken)
                .ifPresent(token -> TenantScope.inShop(token.shopId(), () -> sessions.end(token.hash(), client)));
    }
}
