package com.carservice.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class BreachedPasswordsTest {

    /** SHA-1 of "password": 5BAA6 1E4C9B93F3F0682250B6CF8331B7EE68FD8. */
    private static final String LEAKED = "password";

    private static final String ANSWER = """
            1D2DA4053E34E76F6576ED1DA63134B5E2A:2\r
            1E4C9B93F3F0682250B6CF8331B7EE68FD8:52256179\r
            1E4CBA8A2C2F5D8B2F4B7C4C7C2A0C2B7AA:1""";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final CountDownLatch answerNow = new CountDownLatch(1);
    private HttpServer service;

    @BeforeEach
    void startService() throws IOException {
        service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.start();
    }

    @AfterEach
    void stopService() {
        answerNow.countDown();
        service.stop(0);
    }

    @Test
    void findsALeakedPasswordAndSendsOnlyFiveCharactersOfItsHash() {
        answerWith(200, ANSWER);

        assertThat(breachedPasswords(true).contain(LEAKED)).isTrue();

        assertThat(requests).containsExactly("GET /range/5BAA6 ");
    }

    @Test
    void acceptsAPasswordThatOnlySharesTheStartOfItsHash() {
        answerWith(200, "1E4CBA8A2C2F5D8B2F4B7C4C7C2A0C2B7AA:1");

        assertThat(breachedPasswords(true).contain(LEAKED)).isFalse();
    }

    @Test
    void acceptsThePasswordWhenTheServiceFailsAndLogsNoPartOfItsHash(CapturedOutput log) {
        answerWith(503, "");

        assertThat(breachedPasswords(true).contain(LEAKED)).isFalse();

        assertThat(log).contains("WARN", "without the breach check").doesNotContain("5BAA6");
    }

    @Test
    void doesNotWaitForASlowService(CapturedOutput log) {
        service.createContext("/", exchange -> {
            try {
                answerNow.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        assertThat(breachedPasswords(true).contain(LEAKED)).isFalse();

        assertThat(log).contains("without the breach check").doesNotContain("5BAA6");
    }

    @Test
    void asksNobodyWhenSwitchedOff() {
        answerWith(200, ANSWER);

        assertThat(breachedPasswords(false).contain(LEAKED)).isFalse();

        assertThat(requests).isEmpty();
    }

    private BreachedPasswords breachedPasswords(boolean enabled) {
        URI url = URI.create("http://localhost:" + service.getAddress().getPort());
        return new BreachedPasswords(new BreachedPasswordsProperties(enabled, url, Duration.ofMillis(300)));
    }

    private void answerWith(int status, String body) {
        service.createContext("/", exchange -> {
            String sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + sent);
            byte[] bytes = body.getBytes(StandardCharsets.US_ASCII);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }
}
