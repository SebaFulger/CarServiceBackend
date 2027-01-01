package com.carservice.sms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.carservice.common.Delivery;
import com.carservice.support.SilentServer;
import com.carservice.support.SmsServer;
import com.carservice.support.SmsServer.Reaction;
import com.carservice.support.SmsServer.Received;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

/** What each answer of the provider means, as ADR 0025 has it. Asked over HTTP, of a server that misbehaves. */
@ExtendWith(OutputCaptureExtension.class)
class SmsApiTest {

    private static final String TOKEN = "very-secret-token";
    private static final UUID ID = UUID.fromString("01930000-0000-7000-8000-00000000000a");

    private final SmsServer server = new SmsServer();

    @AfterEach
    void stopTheServer() {
        server.close();
    }

    /** Written out from section 1 of the documentation of SMSAPI. */
    @Test
    void asksAsTheProviderWantsIt() {
        assertThat(send(server.url())).isEqualTo(Delivery.ACCEPTED);

        assertThat(server.received())
                .containsExactly(new Received(
                        "POST",
                        "/sms.do",
                        "Bearer very-secret-token",
                        Map.of(
                                "to", "40744123456",
                                "from", "CarService",
                                "message", "Auto & Co: 100% gata + ITP. Stop: https://a.test/m#x_y-z",
                                "format", "json",
                                "encoding", "utf-8",
                                "max_parts", "2",
                                "nounicode", "1",
                                "check_idx", "1",
                                "idx", "0193000000007000800000000000000a")));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                // A yes
                "200 | {\"count\":1,\"list\":[{\"id\":\"1\",\"number\":\"40744123456\",\"error\":null}]} | ACCEPTED",
                "200 | {\"count\":1,\"list\":[{\"id\":\"1\"}]} | ACCEPTED",
                "200 | {\"error\":53,\"message\":\"Not unique idx parameter\"} | ACCEPTED",
                "400 | {\"error\":53,\"message\":\"Not unique idx parameter\"} | ACCEPTED",
                // Never to this number
                "200 | {\"error\":57,\"message\":\"The number is blacklisted for this user\"} | REFUSED_FOR_GOOD",
                "200 | {\"error\":59,\"message\":\"Number is added to OptOut list\"} | REFUSED_FOR_GOOD",
                "200 | {\"invalid_numbers\":[{\"number\":\"40744123456\",\"submitted_number\":\"40744123456\",\"message\":\"Invalid phone number\"}],\"error\":13,\"message\":\"No correct phonenumbers\"} | REFUSED_FOR_GOOD",
                "400 | {\"invalid_numbers\":[{\"submitted_number\":\"40744123456\"}],\"error\":13} | REFUSED_FOR_GOOD",
                // Not now
                "200 | {\"error\":13,\"message\":\"No correct phonenumbers\"} | REFUSED_FOR_NOW",
                "200 | {\"invalid_numbers\":[{\"number\":\"40700000000\"}],\"error\":13} | REFUSED_FOR_NOW",
                "200 | {\"error\":101,\"message\":\"Authorization failed\"} | REFUSED_FOR_NOW",
                "401 | {\"error\":101,\"message\":\"Authorization failed\"} | REFUSED_FOR_NOW",
                "200 | {\"error\":103,\"message\":\"Insufficient credits\"} | REFUSED_FOR_NOW",
                "500 | {\"error\":103,\"message\":\"Insufficient credits\"} | REFUSED_FOR_NOW",
                "200 | {\"error\":105,\"message\":\"Wrong IP address\"} | REFUSED_FOR_NOW",
                "200 | {\"error\":14,\"message\":\"Wrong sender name\"} | REFUSED_FOR_NOW",
                "200 | {\"error\":94,\"message\":\"Not allowed to send messages with link\"} | REFUSED_FOR_NOW",
                "200 | {\"error\":12,\"message\":\"The message has more parts\"} | REFUSED_FOR_NOW",
                "200 | {\"count\":1,\"list\":[{\"id\":\"1\",\"error\":14}]} | REFUSED_FOR_NOW",
                "401 | <html>Unauthorized</html> | REFUSED_FOR_NOW",
                "404 | `` | REFUSED_FOR_NOW",
                "429 | {\"message\":\"Too many\"} | REFUSED_FOR_NOW",
                // Nobody knows
                "200 | {\"error\":201,\"message\":\"System internal error\"} | NO_ANSWER",
                "200 | {\"error\":999,\"message\":\"System internal error\"} | NO_ANSWER",
                "400 | {\"error\":999,\"message\":\"System internal error\"} | NO_ANSWER",
                "500 | `` | NO_ANSWER",
                "502 | <html>Bad gateway</html> | NO_ANSWER",
                "503 | {\"message\":\"Try later\"} | NO_ANSWER",
                "302 | `` | NO_ANSWER",
                "200 | `` | NO_ANSWER",
                "204 | `` | NO_ANSWER",
                "200 | OK:1460969715572091219:0.16:40744123456 | NO_ANSWER",
                "200 | {\"count\":1,\"list\":[{\"id\":\"1460 | NO_ANSWER",
                "200 | {\"count\":0,\"list\":[]} | NO_ANSWER",
                "200 | {\"count\":1,\"list\":[{\"id\":\"\",\"error\":null}]} | NO_ANSWER",
                "200 | {\"count\":1,\"list\":[{\"error\":null}]} | NO_ANSWER",
                "200 | {\"count\":2,\"list\":[{\"id\":\"1\"},{\"id\":\"2\"}]} | NO_ANSWER",
                "200 | {\"count\":1,\"list\":[{\"id\":\"1\",\"error\":\"INVALID\"}]} | NO_ANSWER",
                "200 | {\"error\":99999999999} | NO_ANSWER",
                "200 | [] | NO_ANSWER",
                "200 | null | NO_ANSWER"
            })
    void readsTheAnswer(int status, String body, Delivery meaning) {
        server.react(SmsServer.answering(status, body));

        assertThat(send(server.url())).isEqualTo(meaning);
        assertThat(server.received()).hasSize(1);
    }

    /** Whether it was taken or not, one request is all that ever leaves. */
    @ParameterizedTest
    @ValueSource(strings = {"hangs", "hangs in the middle", "breaks in the middle", "hangs up"})
    void doesNotKnowWhatBecameOfItWithoutAWholeAnswer(String what) {
        Reaction reaction = switch (what) {
            case "hangs" -> server.hanging();
            case "hangs in the middle" -> server.hangingInTheMiddle();
            case "breaks in the middle" -> SmsServer.breakingInTheMiddle();
            default -> SmsServer.hangingUp();
        };
        server.react(reaction);

        Delivery answer = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> send(server.url()));

        assertThat(answer).isEqualTo(Delivery.NO_ANSWER);
        assertThat(server.received()).hasSize(1);
    }

    /** It would say yes, but nobody reads that far. */
    @Test
    void breaksOffAnAnswerThatIsTooLong() {
        String yes = "{\"count\":1,\"list\":[{\"id\":\"1\"}]}";
        server.react(SmsServer.answering(200, " ".repeat(SmsApi.LONGEST_ANSWER - yes.length()) + yes));
        assertThat(send(server.url())).isEqualTo(Delivery.ACCEPTED);

        server.react(SmsServer.answering(200, " ".repeat(SmsApi.LONGEST_ANSWER - yes.length() + 1) + yes));
        assertThat(send(server.url())).isEqualTo(Delivery.NO_ANSWER);
    }

    @Test
    void doesNotKnowWhatBecameOfItIfNobodyReadsIt() {
        try (var silent = new SilentServer()) {
            assertThat(send("http://localhost:" + silent.port())).isEqualTo(Delivery.NO_ANSWER);
        }
    }

    /** Somebody in between could send the number and the token anywhere. */
    @Test
    void followsNoRedirect() {
        try (var other = new SmsServer()) {
            server.react(SmsServer.redirectingTo(other.url() + "/sms.do"));

            assertThat(send(server.url())).isEqualTo(Delivery.NO_ANSWER);
            assertThat(other.received()).isEmpty();
        }
    }

    @Test
    void knowsThatNothingHasLeftWithoutAConnection() throws IOException {
        String nobodyThere = server.url();
        server.close();

        assertThat(send(nobodyThere)).isEqualTo(Delivery.REFUSED_FOR_NOW);
        assertThat(send("http://sms.invalid")).isEqualTo(Delivery.REFUSED_FOR_NOW);
        assertThat(sendToSomebodyWhoIsTooSlowToConnect()).isEqualTo(Delivery.REFUSED_FOR_NOW);
    }

    /** Neither the token nor the number, which the provider quotes, whatever has happened. */
    @Test
    void logsWhatHappenedWithoutTokenOrNumber(CapturedOutput log) {
        server.react(SmsServer.answering(200, """
                        {"invalid_numbers":[{"number":"40744123456","message":"Invalid 40744123456"}],"error":13,\
                        "message":"No correct phonenumbers: 40744123456"}"""));
        send(server.url());
        server.react(SmsServer.answering(502, "40744123456 very-secret-token"));
        send(server.url());
        server.react(SmsServer.hangingUp());
        send(server.url());
        send("http://sms.invalid/40744123456");

        assertThat(log)
                .contains("SMSAPI did not take an SMS: error 13")
                .contains("SMSAPI said neither yes nor no to an SMS: status 502")
                .contains("No answer from SMSAPI: IOException")
                .contains("No answer from SMSAPI: ConnectException")
                .doesNotContain("744123456", TOKEN);
    }

    /** The system completes connections by itself only until some of them wait. */
    private Delivery sendToSomebodyWhoIsTooSlowToConnect() throws IOException {
        List<Socket> waiting = new ArrayList<>();
        try (var full = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var address = new InetSocketAddress(InetAddress.getLoopbackAddress(), full.getLocalPort());
            try {
                while (waiting.size() < 1_000) {
                    var socket = new Socket();
                    waiting.add(socket);
                    socket.connect(address, 200);
                }
            } catch (SocketTimeoutException e) {
                // Nobody else gets in either.
            }
            return send("http://127.0.0.1:" + full.getLocalPort());
        } finally {
            for (Socket socket : waiting) {
                socket.close();
            }
        }
    }

    private static Delivery send(String url) {
        var settings = new SmsProperties(
                "smsapi", TOKEN, "CarService", URI.create(url), Duration.ofMillis(300), Duration.ofMillis(700));
        return new SmsApi(settings, new JsonMapper())
                .send(ID, "+40744123456", "Auto & Co: 100% gata + ITP. Stop: https://a.test/m#x_y-z");
    }
}
