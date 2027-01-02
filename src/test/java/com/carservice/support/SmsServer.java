package com.carservice.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Answers like SMSAPI, or like something that has broken. Says yes until a test wants something else. */
public final class SmsServer implements AutoCloseable {

    /** @param parameters of the form in the body */
    public record Received(String method, String path, String authorization, Map<String, String> parameters) {

        /** Such as {@code 40744123456}. */
        public String number() {
            return parameters.get("to");
        }

        public String text() {
            return parameters.get("message");
        }
    }

    /** What to do with a request once it has arrived. */
    @FunctionalInterface
    public interface Reaction {
        void to(HttpExchange exchange, Received request) throws IOException;
    }

    private static final Reaction YES = (exchange, request) -> answer(exchange, 200, """
                    {"count":1,"list":[{"id":"1460969715572091219","points":0.16,"number":"%s","date_sent":1460969712,\
                    "submitted_number":"%s","status":"QUEUE","error":null,"idx":"%s","parts":1}]}""".formatted(
                    request.number(), request.number(), request.parameters().get("idx")));

    private final List<Received> received = new CopyOnWriteArrayList<>();
    private final Map<String, Reaction> reactions = new ConcurrentHashMap<>();
    private final CountDownLatch closed = new CountDownLatch(1);
    private final HttpServer server;

    private volatile Reaction usual = YES;

    public SmsServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // One that hangs must not hold up the others.
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::receive);
        server.start();
    }

    public String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /** From now on, to every number that has no reaction of its own. */
    public void react(Reaction reaction) {
        usual = reaction;
    }

    /** @param number such as {@code 40744123456} */
    public void reactTo(String number, Reaction reaction) {
        reactions.put(number, reaction);
    }

    /** Says yes again to this number. */
    public void takeAgain(String number) {
        reactions.remove(number);
    }

    public static Reaction answering(int status, String body) {
        return (exchange, request) -> answer(exchange, status, body);
    }

    /** Has taken the request, and says nothing any more. */
    public Reaction hanging() {
        return (exchange, request) -> hang();
    }

    /** Half of an answer, and then nothing more, with the connection still open. */
    public Reaction hangingInTheMiddle() {
        return (exchange, request) -> {
            sendHalf(exchange);
            hang();
        };
    }

    /** Half of an answer, and then the connection breaks. */
    public static Reaction breakingInTheMiddle() {
        return (exchange, request) -> sendHalf(exchange);
    }

    public static Reaction hangingUp() {
        return (exchange, request) -> exchange.close();
    }

    public static Reaction redirectingTo(String url) {
        return (exchange, request) -> {
            exchange.getResponseHeaders().add("Location", url);
            answer(exchange, 307, "");
        };
    }

    public List<Received> received() {
        return received;
    }

    /** @param number such as {@code 40744123456} */
    public List<Received> receivedFor(String number) {
        return received.stream()
                .filter(request -> number.equals(request.number()))
                .toList();
    }

    @Override
    public void close() {
        closed.countDown();
        server.stop(0);
    }

    private void receive(HttpExchange exchange) throws IOException {
        String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> parameters = Stream.of(form.split("&"))
                .map(each -> each.split("=", 2))
                .filter(each -> each.length == 2)
                .collect(Collectors.toMap(each -> each[0], each -> URLDecoder.decode(each[1], StandardCharsets.UTF_8)));
        var request = new Received(
                exchange.getRequestMethod(),
                exchange.getRequestURI().toString(),
                exchange.getRequestHeaders().getFirst("Authorization"),
                parameters);
        received.add(request);
        try (exchange) {
            reactions.getOrDefault(String.valueOf(request.number()), usual).to(exchange, request);
        }
    }

    private static void answer(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static void sendHalf(HttpExchange exchange) throws IOException {
        exchange.sendResponseHeaders(200, 400);
        exchange.getResponseBody()
                .write("{\"count\":1,\"list\":[{\"id\":\"1460969715572091219\",".getBytes(StandardCharsets.UTF_8));
        exchange.getResponseBody().flush();
    }

    private void hang() {
        try {
            closed.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
