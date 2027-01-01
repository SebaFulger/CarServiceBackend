package com.carservice.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** Stands in for the Pwned Passwords service and knows one leaked password. */
public final class LeakedPasswordService implements AutoCloseable {

    public static final String LEAKED = "parola-de-acasa";

    /** SHA-1 of the password above, cut where the service cuts it. */
    private static final String PREFIX = "8B11A";

    private static final String SUFFIX = "05B050A9F6A02C38B43CA781F2C52A26F4B";

    private final HttpServer server;

    LeakedPasswordService() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/range/", LeakedPasswordService::answer);
        server.start();
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private static void answer(HttpExchange exchange) throws IOException {
        boolean known = exchange.getRequestURI().getPath().equals("/range/" + PREFIX);
        String others = "0018A45C4D1DEF81644B54AB7F969B88D65:10\r\n";
        byte[] body = (known ? others + SUFFIX + ":3" : others).getBytes(StandardCharsets.US_ASCII);
        exchange.sendResponseHeaders(200, body.length);
        try (var out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
