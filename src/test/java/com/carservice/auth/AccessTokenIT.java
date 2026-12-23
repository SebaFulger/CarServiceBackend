package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Forged access tokens. Each one is a real token with a single thing changed, signed here without the library that
 * checks it.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccessTokenIT {

    private static final JsonMapper JSON = new JsonMapper();
    private static final String XSRF = "3f0c4a52-8c0e-4d1a-9d2f-6b1f5f6a7c11";

    /** The prototype kept it in its source code, so anyone who has seen the repository knows it. */
    private static final byte[] PROTOTYPE_KEY =
            Base64.getDecoder().decode("rPyx86jKamtHqrmBbd/wKECfWYt2D6taydTJCxWnsGY=");

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private JwtProperties settings;

    private Session owner;
    private Session stranger;

    @BeforeAll
    void openTwoShops() {
        owner = shops.registerOwner();
        stranger = shops.registerOwner();
    }

    /** Without this, a mistake in the forging below would look like a refusal. */
    @Test
    void acceptsATokenSignedHereWhenNothingIsWrongWithIt() {
        sendTo("/shop", signed(claims())).expect(200);
    }

    @ParameterizedTest
    @MethodSource("forgeries")
    void refusesAForgedTokenWithoutSayingWhy(String token) {
        String withoutToken = api.get("/shop").send().textWithoutRequestId();

        var answer = sendTo("/shop", token).expectError(401, "UNAUTHENTICATED");

        assertThat(answer.textWithoutRequestId()).isEqualTo(withoutToken);
    }

    private Stream<Arguments> forgeries() {
        String[] real = owner.accessToken().split("\\.");
        String theirShop = encoded(JSON.writeValueAsString(claims("shop", stranger.shopId())));
        long now = Instant.now().getEpochSecond();
        return Stream.of(
                argumentSet("another key", token("HmacSHA256", header(), claims(), new byte[32])),
                argumentSet("the key of the prototype", token("HmacSHA256", header(), claims(), PROTOTYPE_KEY)),
                argumentSet("a key id we do not have", token("HmacSHA256", header("kid", "old"), claims(), ourKey())),
                argumentSet("another algorithm", token("HmacSHA512", header("alg", "HS512"), claims(), ourKey())),
                argumentSet("no signature", encoded("{\"alg\":\"none\"}") + "." + real[1] + "."),
                argumentSet("alg none, signature kept", encoded("{\"alg\":\"none\"}") + "." + real[1] + "." + real[2]),
                argumentSet("signature cut off", real[0] + "." + real[1] + "."),
                argumentSet("claims changed after signing", real[0] + "." + theirShop + "." + real[2]),
                argumentSet("a session of another shop", signed(claims("shop", stranger.shopId()))),
                argumentSet("a session that never was", signed(claims("sid", UUID.randomUUID()))),
                argumentSet("expired a second ago", signed(claims("exp", now - 1))),
                argumentSet("no expiry", signed(claims("exp", null))),
                argumentSet("not valid yet", signed(claims("nbf", now + 60))),
                argumentSet("another issuer", signed(claims("iss", "someone-else"))),
                argumentSet("no issuer", signed(claims("iss", null))),
                argumentSet("no shop", signed(claims("shop", null))),
                argumentSet("no session", signed(claims("sid", null))),
                argumentSet("a shop that is not an id", signed(claims("shop", "nord"))),
                argumentSet("a session that is not an id", signed(claims("sid", 7))),
                argumentSet("claims that are not JSON", real[0] + "." + encoded("claims") + "." + real[2]),
                argumentSet("a header that is not JSON", encoded("header") + "." + real[1] + "." + real[2]),
                argumentSet("nothing between the dots", ".."),
                argumentSet("a refresh token", owner.refreshToken()));
    }

    @Test
    void readsOnlyTheFirstAuthorizationHeader() {
        api.get("/shop")
                .header("Authorization", "Bearer garbage")
                .as(owner)
                .send()
                .expectError(401, "UNAUTHENTICATED");
        api.get("/shop")
                .as(owner)
                .header("Authorization", "Bearer garbage")
                .send()
                .expect(200);
    }

    /** Addresses end up in logs and histories, so a token in one must not work. */
    @Test
    void takesNoTokenFromTheAddress() {
        api.get("/shop?access_token=" + owner.accessToken()).send().expectError(401, "UNAUTHENTICATED");
    }

    @Test
    void refreshesByTheCookieAloneWhateverAccessTokenComesWithIt() {
        Session session = shops.signIn(owner.email(), owner.password());

        api.post("/auth/refresh")
                .cookie("refresh_token", session.refreshToken())
                .cookie("XSRF-TOKEN", XSRF)
                .as(session)
                .send()
                .expectError(403, "CSRF_FAILED");
        api.post("/auth/refresh")
                .cookie("refresh_token", session.refreshToken())
                .cookie("XSRF-TOKEN", XSRF)
                .header("X-XSRF-TOKEN", XSRF)
                .header("Authorization", "Bearer " + signed(claims("exp", 1)))
                .send()
                .expect(200);
    }

    /** The next refresh needs that cookie, and an access token has nothing to do with it. */
    @Test
    void leavesTheCsrfCookieAlone() {
        ApiResponse read =
                api.get("/shop").as(owner).cookie("XSRF-TOKEN", XSRF).send().expect(200);
        ApiResponse write = api.post("/vehicles")
                .as(owner)
                .cookie("XSRF-TOKEN", XSRF)
                .json(Bodies.newVehicle())
                .send()
                .expect(201);

        assertThat(read.setCookie("XSRF-TOKEN")).isEmpty();
        assertThat(write.setCookie("XSRF-TOKEN")).isEmpty();
    }

    private ApiResponse sendTo(String path, String token) {
        return api.get(path).header("Authorization", "Bearer " + token).send();
    }

    private byte[] ourKey() {
        return settings.keys().getFirst().secretBytes();
    }

    private Map<String, Object> header() {
        return part(0);
    }

    private Map<String, Object> header(String name, Object value) {
        return changed(header(), name, value);
    }

    private Map<String, Object> claims() {
        return part(1);
    }

    private Map<String, Object> claims(String name, Object value) {
        return changed(claims(), name, value);
    }

    private Map<String, Object> part(int index) {
        byte[] json = Base64.getUrlDecoder().decode(owner.accessToken().split("\\.")[index]);
        return new HashMap<>(JSON.readValue(json, new TypeReference<Map<String, Object>>() {}));
    }

    private static Map<String, Object> changed(Map<String, Object> part, String name, Object value) {
        if (value == null) {
            part.remove(name);
        } else {
            part.put(name, value);
        }
        return part;
    }

    private String signed(Map<String, Object> claims) {
        return token("HmacSHA256", header(), claims, ourKey());
    }

    private static String token(String algorithm, Map<String, Object> header, Map<String, Object> claims, byte[] key) {
        String content = encoded(JSON.writeValueAsString(header)) + "." + encoded(JSON.writeValueAsString(claims));
        try {
            Mac mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(key, algorithm));
            return content + "." + encoded(mac.doFinal(content.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String encoded(String text) {
        return encoded(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String encoded(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
