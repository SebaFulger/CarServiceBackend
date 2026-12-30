package com.carservice.admin;

import com.carservice.common.Sha256;
import com.carservice.common.time.SqlTime;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.stereotype.Repository;

/**
 * The accounts of platform admins and their sessions. A script on the server creates them, and nothing here does. In
 * native SQL, because these tables belong to no shop.
 */
@Repository
class AdminAccounts {

    static final String ROLE = "PLATFORM_ADMIN";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    record Account(UUID id, String passwordHash) {}

    private final JdbcClient jdbc;
    private final AdminProperties settings;
    private final Clock clock;

    AdminAccounts(JdbcClient jdbc, AdminProperties settings, Clock clock) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.clock = clock;
    }

    Optional<Account> find(String email) {
        return jdbc.sql("SELECT id, password_hash FROM platform_admins WHERE email = :email")
                .param("email", email)
                .query(Account.class)
                .optional();
    }

    /**
     * Only as long as the account has the password that was just checked. The script changes it first and then ends the
     * sessions, so none that began with the old one is left behind.
     */
    Optional<AdminSessionResponse> startSession(Account proven) {
        byte[] secret = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(secret);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(settings.sessionLifetime());
        int started = jdbc.sql("""
                        INSERT INTO platform_admin_sessions (token_hash, admin_id, created_at, expires_at)
                        SELECT :tokenHash, id, :now, :expiresAt FROM platform_admins
                         WHERE id = :id AND password_hash = :passwordHash FOR SHARE""")
                .param("tokenHash", Sha256.hex(token))
                .param("now", SqlTime.utc(now))
                .param("expiresAt", SqlTime.utc(expiresAt))
                .param("id", proven.id())
                .param("passwordHash", proven.passwordHash())
                .update();
        return started == 1 ? Optional.of(new AdminSessionResponse(token, expiresAt)) : Optional.empty();
    }

    void endSession(PlatformAdmin admin) {
        jdbc.sql("DELETE FROM platform_admin_sessions WHERE token_hash = :tokenHash")
                .param("tokenHash", admin.tokenHash())
                .update();
    }

    /** Few people, a few times a day, so there is no job for this. */
    void deleteExpiredSessions() {
        jdbc.sql("DELETE FROM platform_admin_sessions WHERE expires_at <= :now")
                .param("now", SqlTime.utc(clock.instant()))
                .update();
    }

    /** Runs on every request, so that a session counts for nothing as soon as it is gone. */
    Authentication authenticate(Authentication presented) {
        String tokenHash = Sha256.hex(((BearerTokenAuthenticationToken) presented).getToken());
        UUID id = jdbc.sql(
                        "SELECT admin_id FROM platform_admin_sessions WHERE token_hash = :hash AND expires_at > :now")
                .param("hash", tokenHash)
                .param("now", SqlTime.utc(clock.instant()))
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new InvalidBearerTokenException("The session is over, or there never was one"));
        return UsernamePasswordAuthenticationToken.authenticated(
                new PlatformAdmin(id, tokenHash), null, List.of(new SimpleGrantedAuthority("ROLE_" + ROLE)));
    }
}
