package com.carservice.push;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;
import tools.jackson.databind.json.JsonMapper;

/** Sends messages to Android phones, through Firebase Cloud Messaging. */
class FcmPushService implements PushService {

    private static final Logger log = LoggerFactory.getLogger(FcmPushService.class);

    private static final String MAY_SEND_MESSAGES = "https://www.googleapis.com/auth/firebase.messaging";
    private static final Duration LONGEST_SIGNATURE = Duration.ofHours(1);

    /** So that a token does not run out on its way. */
    private static final Duration RENEWED_BEFORE = Duration.ofMinutes(5);

    /** What we need of the file that Google hands out. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    private record ServiceAccount(String projectId, String clientEmail, String privateKey, URI tokenUri) {}

    private record AccessToken(String value, Instant usedUntil) {}

    private final ServiceAccount account;
    private final PrivateKey key;
    private final URI messages;
    private final PushHttp http;
    private final JsonMapper json;
    private final Clock clock;

    private AccessToken accessToken = new AccessToken("", Instant.MIN);

    FcmPushService(PushProperties.Fcm settings, PushHttp http, JsonMapper json, Clock clock) {
        this.account = read(settings.credentials());
        this.key = SigningKeys.read("RSA", account.privateKey());
        this.messages = settings.host().resolve("/v1/projects/" + account.projectId() + "/messages:send");
        this.http = http;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public PushPlatform platform() {
        return PushPlatform.ANDROID;
    }

    @Override
    public boolean send(String deviceToken, PushMessage message) {
        return currentToken().map(access -> send(access, deviceToken, message)).orElse(true);
    }

    private boolean send(String access, String deviceToken, PushMessage message) {
        Map<String, Object> body = Map.of(
                "message",
                Map.of(
                        "token", deviceToken,
                        "notification", Map.of("title", message.title(), "body", message.body()),
                        "data", Map.of("path", message.path()),
                        "android",
                                Map.of(
                                        "priority",
                                        "HIGH",
                                        "ttl",
                                        message.keptFor().toSeconds() + "s")));
        var request = HttpRequest.newBuilder(messages)
                .header("Authorization", "Bearer " + access)
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        return http.send(request).map(FcmPushService::isStillThere).orElse(true);
    }

    private static boolean isStillThere(PushHttp.Answer answer) {
        if (answer.status() == 200) {
            return true;
        }
        var error = answer.body().path("error");
        // Not the text of the error, which can quote the address of the phone.
        log.warn(
                "Google did not take a message: {} {}",
                answer.status(),
                error.path("status").asString(""));
        return error.path("details")
                .valueStream()
                .noneMatch(detail -> detail.path("errorCode").asString("").equals("UNREGISTERED"));
    }

    /** Empty if Google does not give one now. */
    private synchronized Optional<String> currentToken() {
        Instant now = clock.instant();
        if (!accessToken.usedUntil().isAfter(now)) {
            String form = "grant_type="
                    + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.US_ASCII)
                    + "&assertion=" + sign(now);
            var request = HttpRequest.newBuilder(account.tokenUri())
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(BodyPublishers.ofString(form));
            Optional<PushHttp.Answer> answer = http.send(request);
            if (answer.isEmpty() || answer.get().status() != 200) {
                log.warn(
                        "Google gives no access to messages: {}",
                        answer.map(PushHttp.Answer::status).orElse(0));
                return Optional.empty();
            }
            var granted = answer.get().body();
            Duration lifetime = Duration.ofSeconds(granted.path("expires_in").asLong(0));
            accessToken = new AccessToken(
                    granted.path("access_token").asString(""),
                    now.plus(lifetime).minus(RENEWED_BEFORE));
        }
        return Optional.of(accessToken.value());
    }

    private String sign(Instant now) {
        try {
            var claims = new JWTClaimsSet.Builder()
                    .issuer(account.clientEmail())
                    .audience(account.tokenUri().toString())
                    .claim("scope", MAY_SEND_MESSAGES)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plus(LONGEST_SIGNATURE)))
                    .build();
            var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ServiceAccount read(String credentials) {
        try {
            return JsonMapper.builder()
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .build()
                    .readValue(credentials, ServiceAccount.class);
        } catch (JacksonException e) {
            // Without the exception, which quotes what it could not read.
            throw new IllegalStateException("APP_PUSH_FCM_CREDENTIALS is not a service account in JSON, see README.md");
        }
    }
}
