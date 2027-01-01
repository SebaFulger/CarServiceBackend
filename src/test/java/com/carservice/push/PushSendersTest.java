package com.carservice.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.support.PushServer;
import com.carservice.support.PushServer.Received;
import com.carservice.support.SilentServer;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

/** What Apple and Google get, and what becomes of their answers. */
@ExtendWith(OutputCaptureExtension.class)
class PushSendersTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final Duration TIMEOUT = Duration.ofMillis(500);
    private static final String PHONE = "secret-address-of-a-phone";
    private static final PushMessage MESSAGE =
            new PushMessage("CarService", "Ai o lucrare nouă", "/service-records/1", Duration.ofHours(4));
    private static final String UNREGISTERED = """
            {"error": {"code": 404, "message": "Requested entity was not found.", "status": "NOT_FOUND", "details": [
              {"@type": "type.googleapis.com/google.firebase.fcm.v1.FcmError", "errorCode": "UNREGISTERED"}]}}""";

    private static PushServer server;

    private final JsonMapper json = new JsonMapper();
    private final AtomicReference<Instant> now = new AtomicReference<>(NOW);
    private final Clock clock = mock();

    @BeforeAll
    static void start() {
        server = new PushServer();
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    @BeforeEach
    void takeEverything() {
        server.answer(200, "{}");
        when(clock.instant()).then(call -> now.get());
    }

    /** The whole body. Whoever adds a field to it adds it to a screen that customers can read. */
    @Test
    void tellsAppleASentenceAndAPathAndNothingElse() throws Exception {
        assertThat(apple(server.url()).send(PHONE + 1, MESSAGE)).isTrue();

        Received message = only(PHONE + 1);
        assertThat(message.path()).isEqualTo("/3/device/" + PHONE + 1);
        assertThat(message.json()).isEqualTo(json.readTree("""
                {"aps": {"alert": {"title": "CarService", "body": "Ai o lucrare nouă"}, "sound": "default"},
                 "path": "/service-records/1"}"""));
        assertThat(message.headers())
                .containsEntry("apns-topic", "ro.carservice.app")
                .containsEntry("apns-push-type", "alert")
                .containsEntry(
                        "apns-expiration",
                        String.valueOf(NOW.plus(Duration.ofHours(4)).getEpochSecond()));
        SignedJWT token = SignedJWT.parse(message.headers().get("authorization").substring("bearer ".length()));
        assertThat(token.verify(new ECDSAVerifier((ECPublicKey) PushServer.APPLE_KEY.getPublic())))
                .isTrue();
        assertThat(token.getHeader().getKeyID()).isEqualTo("KEY1234567");
        assertThat(token.getJWTClaimsSet().getClaims().keySet()).containsExactlyInAnyOrder("iss", "iat");
        assertThat(token.getJWTClaimsSet().getIssuer()).isEqualTo("TEAM123456");
        assertThat(token.getJWTClaimsSet().getIssueTime()).isEqualTo(NOW);
    }

    @Test
    void tellsGoogleASentenceAndAPathAndNothingElse() throws Exception {
        assertThat(google(server.url()).send(PHONE + 2, MESSAGE)).isTrue();

        Received message = only(PHONE + 2);
        assertThat(message.path()).isEqualTo("/v1/projects/carservice-test/messages:send");
        assertThat(message.headers()).containsEntry("authorization", "Bearer google-access");
        assertThat(message.json()).isEqualTo(json.readTree("""
                {"message": {"token": "%s", "notification": {"title": "CarService", "body": "Ai o lucrare nouă"},
                             "data": {"path": "/service-records/1"}, "android": {"priority": "HIGH", "ttl": "14400s"}}}""".formatted(PHONE + 2)));
        String form = URLDecoder.decode(accesses().getLast().text(), StandardCharsets.UTF_8);
        assertThat(form).startsWith("grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=");
        SignedJWT request = SignedJWT.parse(form.substring(form.lastIndexOf('=') + 1));
        assertThat(request.verify(new RSASSAVerifier((RSAPublicKey) PushServer.GOOGLE_KEY.getPublic())))
                .isTrue();
        assertThat(request.getJWTClaimsSet().getIssuer()).isEqualTo("push@carservice-test.test");
        assertThat(request.getJWTClaimsSet().getAudience()).containsExactly(server.url() + "/token");
        assertThat(request.getJWTClaimsSet().getStringClaim("scope"))
                .isEqualTo("https://www.googleapis.com/auth/firebase.messaging");
        assertThat(request.getJWTClaimsSet().getExpirationTime()).isEqualTo(NOW.plus(Duration.ofHours(1)));
    }

    /** Apple refuses a sender who makes them too often, and a token after an hour. */
    @Test
    void usesEachTokenForAWhile() {
        PushService apple = apple(server.url());
        PushService google = google(server.url());
        int before = accesses().size();

        for (int minutes : List.of(0, 40, 41)) {
            now.set(NOW.plus(Duration.ofMinutes(minutes)));
            apple.send(PHONE + 3, MESSAGE);
            google.send(PHONE + 4, MESSAGE);
        }
        now.set(NOW.plus(Duration.ofMinutes(56)));
        google.send(PHONE + 4, MESSAGE);

        List<String> tokens = server.messagesTo(PHONE + 3).stream()
                .map(message -> message.headers().get("authorization"))
                .toList();
        assertThat(tokens.get(1)).isEqualTo(tokens.get(0));
        assertThat(tokens.get(2)).isNotEqualTo(tokens.get(0));
        assertThat(accesses()).hasSize(before + 2);
    }

    @ParameterizedTest
    @CsvSource({"410, false", "400, true", "403, true", "404, true", "429, true", "500, true"})
    void forgetsAPhoneOnlyIfAppleSaysItIsGone(int status, boolean stillThere, CapturedOutput log) {
        server.answer(status, "{\"reason\": \"Whatever\"}");

        assertThat(apple(server.url()).send(PHONE, MESSAGE)).isEqualTo(stillThere);

        assertThat(log).contains(status + " Whatever").doesNotContain(PHONE);
    }

    @Test
    void forgetsAPhoneOnlyIfGoogleSaysItIsGone(CapturedOutput log) {
        PushService google = google(server.url());

        server.answer(404, UNREGISTERED);
        assertThat(google.send(PHONE, MESSAGE)).isFalse();

        for (int status : List.of(400, 404, 410, 429, 503)) {
            server.answer(status, """
                    {"error": {"message": "Not a valid address: %s", "status": "WHATEVER"}}""".formatted(PHONE));
            assertThat(google.send(PHONE, MESSAGE)).as("after %s", status).isTrue();
        }
        assertThat(log).contains("429 WHATEVER").doesNotContain(PHONE);
    }

    @ParameterizedTest
    @EnumSource
    void givesUpOnAServiceThatDoesNotAnswer(PushPlatform platform, CapturedOutput log) {
        try (var silent = new SilentServer()) {
            PushService service = platform == PushPlatform.IOS
                    ? apple("http://localhost:" + silent.port())
                    : google("http://localhost:" + silent.port());

            assertThat(service.send(PHONE, MESSAGE)).isTrue();
        }
        server.answer(500, "<html>");
        assertThat(apple(server.url()).send(PHONE, MESSAGE)).isTrue();

        assertThat(log).contains("No answer to a message for a phone").doesNotContain(PHONE);
    }

    /** The address comes from a client. */
    @ParameterizedTest
    @ValueSource(strings = {"../../token", "a/b", "a?b=c", "a#b", "a b", "a\r\nx: y"})
    void cannotBeSentSomewhereElse(String deviceToken) {
        int before = server.received(any -> true).size();

        apple(server.url()).send(deviceToken, MESSAGE);

        List<Received> sent = server.received(any -> true);
        assertThat(sent).hasSize(before + 1);
        assertThat(sent.getLast().path()).matches("/3/device/[^/?#]+");
        assertThat(sent.getLast().headers()).doesNotContainKey("x");
    }

    @Test
    void readsAKeyHoweverItsLinesHaveBecomeOne() {
        String base64 = server.settings().get("apns.key");
        for (String key : Stream.of(
                        "-----BEGIN PRIVATE KEY-----\n%s\n-----END PRIVATE KEY-----\n",
                        "-----BEGIN PRIVATE KEY-----\\n%s\\n-----END PRIVATE KEY-----", " %s ")
                .map(form -> form.formatted(base64))
                .toList()) {
            assertThat(SigningKeys.read("EC", key)).isEqualTo(PushServer.APPLE_KEY.getPrivate());
        }
    }

    @Test
    void neverQuotesAKeyThatItCannotRead() {
        assertThatIllegalStateException()
                .isThrownBy(() -> SigningKeys.read("EC", "geheim"))
                .withMessage("A key for messages to phones cannot be read, see README.md")
                .withNoCause();
        assertThatIllegalStateException()
                .isThrownBy(() -> google("{\"private_key\": \"geheim", server.url()))
                .withNoCause()
                .withMessageNotContaining("geheim");
        assertThat(new PushProperties.Fcm("geheim", URI.create(server.url())))
                .asString()
                .doesNotContain("geheim");
    }

    private PushService apple(String host) {
        var settings = new PushProperties.Apns(
                server.settings().get("apns.key"), "KEY1234567", "TEAM123456", "ro.carservice.app", URI.create(host));
        return new ApnsPushService(settings, new PushHttp(json, TIMEOUT), json, clock);
    }

    private PushService google(String host) {
        return google(server.credentials(), host);
    }

    private PushService google(String credentials, String host) {
        return new FcmPushService(
                new PushProperties.Fcm(credentials, URI.create(host)), new PushHttp(json, TIMEOUT), json, clock);
    }

    private static List<Received> accesses() {
        return server.received(request -> request.path().equals("/token"));
    }

    private static Received only(String deviceToken) {
        assertThat(server.messagesTo(deviceToken)).hasSize(1);
        return server.messagesTo(deviceToken).getFirst();
    }
}
