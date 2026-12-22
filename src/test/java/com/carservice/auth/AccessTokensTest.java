package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;

class AccessTokensTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final UUID USER = UUID.fromString("0193f0a1-0000-7000-8000-000000000011");
    private static final UUID SHOP = UUID.fromString("0193f0a1-0000-7000-8000-000000000001");
    private static final UUID SESSION = UUID.fromString("0193f0a1-0000-7000-8000-000000000021");

    private static final JwtProperties.Key OLD = key("2026-06", 1);
    private static final JwtProperties.Key NEW = key("2026-12", 2);

    @Test
    void saysWhoIsAskingButNotWhatTheyMayDo() {
        Jwt token = tokens(NOW, NEW).decode(issue(tokens(NOW, NEW)));

        assertThat(token.getHeaders()).containsEntry("kid", "2026-12").containsEntry("alg", "HS256");
        assertThat(token.getClaims())
                .containsOnlyKeys("iss", "sub", "shop", "sid", "iat", "exp")
                .containsEntry("sub", USER.toString())
                .containsEntry("shop", SHOP.toString())
                .containsEntry("sid", SESSION.toString())
                .containsEntry("exp", NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    void signsWithTheFirstKeyAndStillAcceptsTheOthers() {
        String beforeRotation = issue(tokens(NOW, OLD));
        AccessTokens rotated = tokens(NOW, NEW, OLD);

        assertThat(rotated.decode(beforeRotation).getHeaders()).containsEntry("kid", "2026-06");
        assertThat(rotated.decode(issue(rotated)).getHeaders()).containsEntry("kid", "2026-12");
    }

    @Test
    void refusesATokenWhoseKeyWasRemoved() {
        assertRefused(tokens(NOW, NEW), issue(tokens(NOW, OLD)));
    }

    @Test
    void refusesATokenSignedByAnotherKeyUnderAKnownId() {
        assertRefused(tokens(NOW, NEW), issue(tokens(NOW, key("2026-12", 3))));
    }

    @Test
    void refusesATokenWithoutASignature() {
        String claims = issue(tokens(NOW, NEW)).split("\\.")[1];
        String header = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));

        assertRefused(tokens(NOW, NEW), header + "." + claims + ".");
    }

    @Test
    void refusesATokenRightAfterItsFifteenMinutes() {
        String token = issue(tokens(NOW, NEW));
        Instant end = NOW.plus(Duration.ofMinutes(15));

        assertThat(tokens(end, NEW).decode(token).getSubject()).isEqualTo(USER.toString());
        assertRefused(tokens(end.plusMillis(1), NEW), token);
    }

    @Test
    void refusesATokenFromAnotherIssuer() {
        var other = new AccessTokens(
                new JwtProperties("someone-else", Duration.ofMinutes(15), List.of(NEW)),
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertRefused(tokens(NOW, NEW), issue(other));
    }

    private static void assertRefused(AccessTokens tokens, String token) {
        assertThatExceptionOfType(BadJwtException.class).isThrownBy(() -> tokens.decode(token));
    }

    private static String issue(AccessTokens tokens) {
        return tokens.issue(USER, SHOP, SESSION);
    }

    private static AccessTokens tokens(Instant now, JwtProperties.Key... keys) {
        var properties = new JwtProperties("carservice", Duration.ofMinutes(15), List.of(keys));
        return new AccessTokens(properties, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static JwtProperties.Key key(String id, int seed) {
        byte[] secret = new byte[32];
        Arrays.fill(secret, (byte) seed);
        return new JwtProperties.Key(id, Base64.getEncoder().encodeToString(secret));
    }
}
