package com.carservice.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/** Stands in for Sentry and keeps what it is sent, as it is sent. */
public final class SentryInbox implements AutoCloseable {

    private final HttpServer server;
    private final BlockingQueue<String> received = new LinkedBlockingQueue<>();

    public SentryInbox() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::keep);
        server.start();
    }

    public String dsn() {
        return "http://key@localhost:" + server.getAddress().getPort() + "/1";
    }

    /** Three lines of JSON: about the delivery, about the report, and the report. */
    public String next() throws InterruptedException {
        String report = received.poll(10, TimeUnit.SECONDS);
        if (report == null) {
            throw new AssertionError("Nothing was reported");
        }
        return report;
    }

    /** What came after it. */
    public Collection<String> rest() {
        return received;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void keep(HttpExchange exchange) throws IOException {
        try (var body = new GZIPInputStream(exchange.getRequestBody())) {
            received.add(new String(body.readAllBytes(), StandardCharsets.UTF_8));
        }
        exchange.sendResponseHeaders(200, -1);
        exchange.close();
    }
}
