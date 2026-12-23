package com.carservice.auth;

import com.carservice.tenancy.SignedInUser;
import com.carservice.tenancy.TenantScope;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Looks up who is behind a verified access token, and whether they still have access. It runs on every request, so
 * signing out, a new role, a deactivated account or a suspended shop all count from the next one.
 */
@Component
class AccountCheck {

    private final UserSessionRepository sessions;
    private final Clock clock;

    AccountCheck(UserSessionRepository sessions, Clock clock) {
        this.sessions = sessions;
        this.clock = clock;
    }

    AbstractAuthenticationToken authenticate(Jwt token) {
        UUID shopId = idIn(token, AccessTokens.SHOP);
        UUID sessionId = idIn(token, AccessTokens.SESSION);
        SignedInUser user = TenantScope.inShop(shopId, () -> sessions.findSignedInUser(sessionId, clock.instant()))
                .orElseThrow(() -> new InvalidBearerTokenException("The session no longer gives access"));
        var role = new SimpleGrantedAuthority("ROLE_" + user.role());
        return UsernamePasswordAuthenticationToken.authenticated(user, null, List.of(role));
    }

    /** Our own tokens always have both ids. Another program that signs with the same key may leave them out. */
    private static UUID idIn(Jwt token, String claim) {
        try {
            return UUID.fromString(Objects.requireNonNullElse(token.getClaimAsString(claim), ""));
        } catch (IllegalArgumentException e) {
            throw new InvalidBearerTokenException("The token has no valid " + claim, e);
        }
    }
}
