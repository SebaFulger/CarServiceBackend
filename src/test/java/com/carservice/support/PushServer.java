package com.carservice.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for Apple's and Google's services for messages, and for the one where Google gives access to them. */
public final class PushServer implements AutoCloseable {

    /** @param headers in lowercase */
    public record Received(String path, Map<String, String> headers, String text) {

        public JsonNode json() {
            return JSON.readTree(text);
        }
    }

    public static final KeyPair APPLE_KEY = newKey("EC");
    public static final KeyPair GOOGLE_KEY = newKey("RSA");
    public static final String PROJECT = "carservice-test";

    private static final JsonMapper JSON = new JsonMapper();

    private final List<Received> received = new CopyOnWriteArrayList<>();
    private final HttpServer server;

    private volatile int status = 200;
    private volatile String answer = "{}";

    public PushServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::receive);
        server.start();
    }

    public String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /** As in the variables of a server: without the lines around the key, and in one line. */
    public Map<String, String> settings() {
        return Map.of(
                "apns.key",
                        Base64.getEncoder()
                                .encodeToString(APPLE_KEY.getPrivate().getEncoded()),
                "apns.key-id", "KEY1234567",
                "apns.team-id", "TEAM123456",
                "apns.topic", "ro.carservice.app",
                "apns.host", url(),
                "fcm.host", url(),
                "fcm.credentials", credentials());
    }

    /** As Google hands it out, with fields that nobody needs. */
    public String credentials() {
        String key = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'})
                        .encodeToString(GOOGLE_KEY.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        return JSON.writeValueAsString(Map.of(
                "type",
                "service_account",
                "project_id",
                PROJECT,
                "private_key_id",
                "abc",
                "private_key",
                key,
                "client_email",
                "push@carservice-test.test",
                "token_uri",
                url() + "/token"));
    }

    /** From now on, to every message. */
    public void answer(int newStatus, String body) {
        status = newStatus;
        answer = body;
    }

    public List<Received> received(Predicate<Received> which) {
        return received.stream().filter(which).toList();
    }

    /** Messages for this address, whichever service has it. */
    public List<Received> messagesTo(String deviceToken) {
        return received(request -> !request.path().equals("/token")
                && (request.path().endsWith("/" + deviceToken) || request.text().contains("\"" + deviceToken + "\"")));
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void receive(HttpExchange exchange) throws IOException {
        String text = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        var headers = new TreeMap<String, String>();
        exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(), values.getFirst()));
        String path = exchange.getRequestURI().getRawPath();
        received.add(new Received(path, headers, text));
        boolean access = path.equals("/token");
        byte[] body = (access ? "{\"access_token\":\"google-access\",\"expires_in\":3599}" : answer)
                .getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(access ? 200 : status, body.length == 0 ? -1 : body.length);
        try (var out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static KeyPair newKey(String algorithm) {
        try {
            var generator = KeyPairGenerator.getInstance(algorithm);
            if (algorithm.equals("EC")) {
                generator.initialize(new ECGenParameterSpec("secp256r1"));
            } else {
                generator.initialize(2048);
            }
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
