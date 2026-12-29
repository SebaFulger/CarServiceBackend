package com.carservice.support;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.StringJoiner;
import java.util.function.IntSupplier;
import tools.jackson.databind.json.JsonMapper;

/** Talks to the API as a real client does: over HTTP, and with only the headers and cookies the test asks for. */
public final class ApiClient {

    /** Any value will do, as long as the cookie and the header agree. */
    public static final String CSRF_TOKEN = "3f0c4a52-8c0e-4d1a-9d2f-6b1f5f6a7c11";

    private static final JsonMapper JSON = new JsonMapper();

    private final HttpClient http =
            HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final IntSupplier port;
    private final IntSupplier managementPort;

    ApiClient(IntSupplier port, IntSupplier managementPort) {
        this.port = port;
        this.managementPort = managementPort;
    }

    public Call get(String path) {
        return call("GET", path);
    }

    public Call post(String path) {
        return call("POST", path);
    }

    public Call put(String path) {
        return call("PUT", path);
    }

    public Call delete(String path) {
        return call("DELETE", path);
    }

    /** The path is relative to /api/v1, here and in the methods above. */
    public Call call(String method, String path) {
        return outsideTheApi(method, "/api/v1" + path);
    }

    public Call outsideTheApi(String method, String path) {
        return new Call(method, port, path);
    }

    /** Where the health checks and the metrics are. */
    public Call atTheManagementPort(String method, String path) {
        return new Call(method, managementPort, path);
    }

    /**
     * Sends what no HTTP client would.
     *
     * @param request its lines, without the empty one at the end
     * @return the whole answer, as it came
     */
    public String sendRaw(String request) {
        try (var socket = new Socket("localhost", port.getAsInt())) {
            socket.setSoTimeout(5_000);
            String lines = request.replace("\n", "\r\n") + "\r\n\r\n";
            socket.getOutputStream().write(lines.getBytes(StandardCharsets.ISO_8859_1));
            socket.shutdownOutput();
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Text for a query. */
    public static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    public final class Call {

        private final String method;
        private final HttpRequest.Builder request;
        private final StringJoiner cookies = new StringJoiner("; ");
        private BodyPublisher body = BodyPublishers.noBody();

        private Call(String method, IntSupplier port, String path) {
            this.method = method;
            this.request = HttpRequest.newBuilder(URI.create("http://localhost:" + port.getAsInt() + path));
        }

        public Call as(Session session) {
            return header("Authorization", "Bearer " + session.accessToken());
        }

        public Call header(String name, String value) {
            request.header(name, value);
            return this;
        }

        public Call cookie(String name, String value) {
            cookies.add(name + "=" + value);
            return this;
        }

        /** The cookie and the header that the web app sends with a refresh and a sign-out. */
        public Call csrf() {
            return cookie("XSRF-TOKEN", CSRF_TOKEN).header("X-XSRF-TOKEN", CSRF_TOKEN);
        }

        /** Any object Jackson can write, usually a map. */
        public Call json(Object value) {
            return body("application/json", JSON.writeValueAsString(value));
        }

        public Call body(String contentType, String content) {
            body = BodyPublishers.ofString(content);
            return header("Content-Type", contentType);
        }

        public Call file(String contentType, byte[] content) {
            body = BodyPublishers.ofByteArray(content);
            return header("Content-Type", contentType);
        }

        /** Sends JSON in chunks, without a Content-Length. */
        public Call chunkedJson(String content) {
            return chunkedFile("application/json", content.getBytes());
        }

        public Call chunkedFile(String contentType, byte[] content) {
            body = BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(content));
            return header("Content-Type", contentType);
        }

        public ApiResponse send() {
            if (cookies.length() > 0) {
                request.header("Cookie", cookies.toString());
            }
            try {
                return ApiResponse.of(http.send(request.method(method, body).build(), BodyHandlers.ofByteArray()));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }
}
