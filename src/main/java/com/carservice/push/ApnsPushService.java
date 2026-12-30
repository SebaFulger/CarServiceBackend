package com.carservice.push;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.ECPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/** Sends messages to iPhones, through the Apple Push Notification service. */
class ApnsPushService implements PushService {

    private static final Logger log = LoggerFactory.getLogger(ApnsPushService.class);

    private static final int GONE = 410;

    /** Apple refuses a token that is older than an hour, and a sender who makes a new one more than every 20 minutes. */
    private static final Duration TOKEN_USED_FOR = Duration.ofMinutes(40);

    /** A phone that was off for longer has the job in its list by then. */
    private static final Duration KEPT_FOR = Duration.ofDays(1);

    private final PushProperties.Apns settings;
    private final ECPrivateKey key;
    private final PushHttp http;
    private final JsonMapper json;
    private final Clock clock;

    private String token;
    private Instant tokenMadeAt = Instant.MIN;

    ApnsPushService(PushProperties.Apns settings, PushHttp http, JsonMapper json, Clock clock) {
        this.settings = settings;
        this.key = (ECPrivateKey) SigningKeys.read("EC", settings.key());
        this.http = http;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public PushPlatform platform() {
        return PushPlatform.IOS;
    }

    @Override
    public boolean send(String deviceToken, PushMessage message) {
        Map<String, Object> body = Map.of(
                "aps",
                Map.of("alert", Map.of("title", message.title(), "body", message.body()), "sound", "default"),
                "path",
                message.path());
        // The token comes from a client, so it must not be able to name another address.
        String path = "/3/device/" + URLEncoder.encode(deviceToken, StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(settings.host().resolve(path))
                .header("authorization", "bearer " + currentToken())
                .header("apns-topic", settings.topic())
                .header("apns-push-type", "alert")
                .header(
                        "apns-expiration",
                        String.valueOf(clock.instant().plus(KEPT_FOR).getEpochSecond()))
                .POST(BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        int status = http.send(request)
                .map(answer -> {
                    if (answer.status() != 200) {
                        log.warn(
                                "Apple did not take a message: {} {}",
                                answer.status(),
                                answer.body().path("reason").asString(""));
                    }
                    return answer.status();
                })
                .orElse(0);
        return status != GONE;
    }

    private synchronized String currentToken() {
        Instant now = clock.instant();
        if (tokenMadeAt.plus(TOKEN_USED_FOR).isBefore(now)) {
            token = sign(now);
            tokenMadeAt = now;
        }
        return token;
    }

    private String sign(Instant now) {
        try {
            var header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                    .keyID(settings.keyId())
                    .build();
            var claims = new JWTClaimsSet.Builder()
                    .issuer(settings.teamId())
                    .issueTime(Date.from(now))
                    .build();
            var jwt = new SignedJWT(header, claims);
            jwt.sign(new ECDSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
