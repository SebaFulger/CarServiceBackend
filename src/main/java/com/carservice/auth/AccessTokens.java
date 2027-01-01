package com.carservice.auth;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Signs and verifies access tokens. They say who is asking and carry no role: what someone may do is read from the
 * database on each request.
 */
@Component
class AccessTokens implements JwtDecoder {

    static final String SHOP = "shop";
    static final String SESSION = "sid";

    private final JwtProperties properties;
    private final Clock clock;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;

    AccessTokens(JwtProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        JWKSource<SecurityContext> keys = new ImmutableJWKSet<>(new JWKSet(
                properties.keys().stream().map(AccessTokens::signingKey).toList()));
        this.encoder = new NimbusJwtEncoder(keys);
        this.decoder = decoder(keys, properties.issuer(), clock);
    }

    String issue(UUID userId, UUID shopId, UUID sessionId) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(userId.toString())
                .claim(SHOP, shopId.toString())
                .claim(SESSION, sessionId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTokenLifetime()))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256)
                .keyId(properties.keys().getFirst().id())
                .build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    Duration lifetime() {
        return properties.accessTokenLifetime();
    }

    @Override
    public Jwt decode(String token) throws JwtException {
        return decoder.decode(token);
    }

    private static JWK signingKey(JwtProperties.Key key) {
        return new OctetSequenceKey.Builder(key.secretBytes())
                .keyID(key.id())
                .algorithm(JWSAlgorithm.HS256)
                .build();
    }

    private static JwtDecoder decoder(JWKSource<SecurityContext> keys, String issuer, Clock clock) {
        var processor = new DefaultJWTProcessor<SecurityContext>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.HS256, keys));
        // The validators below check the claims by our clock and without the minute of tolerance Nimbus adds.
        processor.setJWTClaimsSetVerifier((claims, context) -> {});

        var lifetime = new JwtTimestampValidator(Duration.ZERO);
        lifetime.setAllowEmptyExpiryClaim(false);
        lifetime.setClock(clock);
        var decoder = new NimbusJwtDecoder(processor);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(lifetime, new JwtIssuerValidator(issuer)));
        return decoder;
    }
}
