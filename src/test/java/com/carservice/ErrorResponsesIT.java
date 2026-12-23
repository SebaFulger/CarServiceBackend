package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.Environment;

/** Refusals that no feature decides. Each one has the common body and a request id, wherever it comes from. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ErrorResponsesIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Environment environment;

    @ParameterizedTest
    @CsvSource({
        "GET, /api/v1/shop",
        "GET, /api/v1/nothing-here",
        "GET, /api/v1/admin/shops",
        "GET, /",
        "GET, /error",
        "GET, /v3/api-docs",
        "GET, /swagger-ui/index.html",
        "OPTIONS, /api/v1/vehicles"
    })
    void refusesEverythingToStrangers(String method, String path) {
        api.outsideTheApi(method, path).send().expectError(401, "UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/admin/shops", "/", "/error", "/v3/api-docs", "/swagger-ui/index.html"})
    void keepsSignedInUsersInsideTheApi(String path) {
        Session owner = shops.registerOwner();

        api.outsideTheApi("GET", path).as(owner).send().expectError(403, "FORBIDDEN");
    }

    @ParameterizedTest
    @ValueSource(strings = {"garbage", "a.b.c", "", "\"quoted\""})
    void refusesAnAccessTokenItDidNotIssue(String token) {
        api.get("/nothing-here")
                .header("Authorization", "Bearer " + token)
                .send()
                .expectError(401, "UNAUTHENTICATED");
    }

    @Test
    void answersAnUnknownPathWithNotFound() {
        api.get("/nothing-here").as(shops.registerOwner()).send().expectError(404, "NOT_FOUND");
    }

    @Test
    void refusesAMethodTheEndpointDoesNotHave() {
        api.put("/auth/csrf").as(shops.registerOwner()).send().expectError(405, "METHOD_NOT_ALLOWED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/x-www-form-urlencoded", "application/xml", "application/yaml"})
    void acceptsNothingButJson(String contentType) {
        api.post("/auth/login")
                .body(contentType, "email=a@shop.test&password=parola")
                .send()
                .expectError(415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void answersInNothingButJson() {
        api.post("/auth/login")
                .header("Accept", "application/xml")
                .json(Map.of("email", "a@shop.test", "password", "parola"))
                .send()
                .expectError(406, "NOT_ACCEPTABLE");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "{",
                "[]",
                "\"text\"",
                "null",
                "{\"email\": \"a@shop.test\", \"email\": \"b@shop.test\", \"password\": \"parola\"}",
                "{\"email\": \"a@shop.test\", \"password\": \"par\\u0000ola\"}",
                "{\"email\": \"a@shop.test\", \"password\": \"half a pair \\ud83d\"}",
                "{\"email\": \"a@shop.test\", \"password\": \"\\ude97 the other half\"}",
                "{\"email\": \"a@shop.test\", \"password\": \"parola\"} {}"
            })
    void refusesABodyItCannotRead(String body) {
        api.post("/auth/login").body("application/json", body).send().expectError(400, "MALFORMED_REQUEST");
    }

    @Test
    void namesAFieldOfTheWrongType() {
        api.post("/auth/login")
                .json(Map.of("email", 5, "password", "parola"))
                .send()
                .expectError(400, "VALIDATION_FAILED", "email INVALID_FORMAT");
    }

    @Test
    void refusesABodyOverTheLimitWhetherOrNotItsLengthIsAnnounced() {
        String body = "{\"email\": \"" + "a".repeat(64 * 1024) + "\"}";

        api.post("/auth/login").body("application/json", body).send().expectError(413, "PAYLOAD_TOO_LARGE");
        api.post("/auth/login").chunkedJson(body).send().expectError(413, "PAYLOAD_TOO_LARGE");
    }

    @Test
    void readsABodySentInChunks() {
        api.post("/auth/login")
                .chunkedJson("{\"email\": \"a@shop.test\"}")
                .send()
                .expectError(400, "VALIDATION_FAILED", "password REQUIRED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1//shop", "/api/v1/shop;a=b", "/api/v1/users/..%2Fshop", "/api/v1/users/%00"})
    void refusesAUrlThatCouldMeanTwoThings(String path) {
        api.outsideTheApi("GET", path).send().expectError(400, "MALFORMED_REQUEST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/users/%20", "/vehicles/%20", "/service-records/%20"})
    void namesABlankIdInThePath(String path) {
        api.get(path).as(shops.registerOwner()).send().expectError(400, "VALIDATION_FAILED", "id INVALID_FORMAT");
    }

    /** What an ordinary client would not even send. Tomcat refuses most of these before our filters see them. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "NONSENSE",
                "GET /api/v1/shop HTTP/1.1",
                "GET /api/v1/users/%zz HTTP/1.1\nHost: localhost",
                "GET /api/v1/users/<x> HTTP/1.1\nHost: localhost",
                "GET /../../etc HTTP/1.1\nHost: localhost",
                "POST /api/v1/auth/login HTTP/1.1\nHost: localhost\nTransfer-Encoding: unknown",
                "POST /api/v1/auth/login HTTP/1.1\nHost: localhost\nContent-Length: many",
                "POST /api/v1/auth/login HTTP/1.1\nHost: localhost\nContent-Length: 100\n\nonly half of it",
                "POST /api/v1/auth/login HTTP/1.1\nHost: localhost\nTransfer-Encoding: chunked\n\nbroken"
            })
    void answersEvenAnUnreadableRequestWithTheCommonBody(String request, CapturedOutput log) throws IOException {
        assertUnreadable(sendRaw(request));

        assertThat(log).doesNotContain("Unexpected error");
    }

    /** Tomcat decodes the query when the controller asks for it, long after every filter. */
    @Test
    void refusesAQueryThatCannotBeDecoded(CapturedOutput log) throws IOException {
        String token = shops.registerOwner().accessToken();

        assertUnreadable(sendRaw(
                "GET /api/v1/vehicles?q=%zz HTTP/1.1\nHost: localhost\nConnection: close\nAuthorization: Bearer "
                        + token));

        assertThat(log).doesNotContain("Unexpected error");
    }

    private static void assertUnreadable(String response) {
        assertThat(response)
                .startsWith("HTTP/1.1 400")
                .contains("Content-Type: application/json", "\"status\":400,\"code\":\"MALFORMED_REQUEST\"")
                .doesNotContain("<html", "Tomcat");
        String requestId = response.replaceAll("(?s).*X-Request-Id: (\\S+).*", "$1");
        assertThat(response).contains("\"requestId\":\"" + requestId + "\"");
    }

    private String sendRaw(String request) throws IOException {
        try (var socket = new Socket("localhost", environment.getRequiredProperty("local.server.port", int.class))) {
            socket.setSoTimeout(5_000);
            String lines = request.replace("\n", "\r\n") + "\r\n\r\n";
            socket.getOutputStream().write(lines.getBytes(StandardCharsets.ISO_8859_1));
            socket.shutdownOutput();
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
