package com.carservice.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import ch.qos.logback.classic.Logger;
import com.carservice.support.SentryInbox;
import io.sentry.Sentry;
import io.sentry.logback.SentryAppender;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.stream.StreamSupport;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads what goes over the wire, because the library adds to a report until it is sent. */
@ExtendWith(OutputCaptureExtension.class)
class ErrorReportsTest {

    private static final JsonMapper JSON = new JsonMapper();
    private static final Logger ROOT = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    private static final Logger log = (Logger) LoggerFactory.getLogger(ErrorReportsTest.class);

    private SentryInbox sentry;

    @BeforeEach
    void openInbox() throws IOException {
        sentry = new SentryInbox();
    }

    @AfterEach
    void stopReporting() {
        Sentry.close();
        ROOT.iteratorForAppenders().forEachRemaining(appender -> {
            if (appender instanceof SentryAppender) {
                ROOT.detachAppender(appender);
            }
        });
        sentry.close();
    }

    @Test
    void reportsWhereAnErrorHappenedAndNothingItSaid() throws Exception {
        startReportingTo(sentry.dsn());
        var cause = new IOException("Popescu, the cause");
        cause.addSuppressed(new IllegalStateException("Popescu, suppressed"));
        var error = new IllegalArgumentException("Popescu", cause);
        Sentry.setTag("customer", "Popescu");
        Sentry.addBreadcrumb("Popescu");

        try (var requestId = MDC.putCloseable("requestId", "0c5e");
                var customer = MDC.putCloseable("customer", "Popescu")) {
            log.error("Popescu {}", "Popescu", error);
        }

        String sent = sentry.next();
        assertThat(sent).doesNotContain("Popescu");
        List<JsonNode> lines = sent.lines().map(JSON::readTree).toList();
        assertThat(lines).hasSize(3);
        assertThat(lines.getFirst().propertyNames()).containsExactlyInAnyOrder("event_id", "sdk", "trace", "sent_at");
        JsonNode report = lines.getLast();
        assertThat(report.propertyNames())
                .containsExactlyInAnyOrder(
                        "event_id", "timestamp", "platform", "environment", "release", "tags", "exception", "contexts");
        assertThat(report.get("contexts")).isEmpty();
        assertThat(report.get("environment").stringValue()).isEqualTo("staging");
        assertThat(report.get("release").stringValue()).isEqualTo("r42-1");
        assertThat(report.get("tags")).hasToString("{\"requestId\":\"0c5e\"}");
        JsonNode exceptions = report.get("exception").get("values");
        assertThat(exceptions)
                .extracting(exception -> exception.get("type").stringValue())
                .containsExactly("IllegalStateException", "IOException", "IllegalArgumentException");
        assertThat(exceptions).allSatisfy(exception -> {
            assertThat(exception.propertyNames()).containsExactlyInAnyOrder("type", "module", "stacktrace");
            assertThat(exception.get("stacktrace").propertyNames()).containsExactly("frames");
        });
        List<JsonNode> frames = StreamSupport.stream(
                        exceptions.get(2).get("stacktrace").get("frames").spliterator(), false)
                .toList();
        assertThat(frames)
                .allSatisfy(frame ->
                        assertThat(frame.propertyNames()).isSubsetOf("module", "function", "filename", "lineno"));
        assertThat(frames.getLast().get("function").stringValue())
                .isEqualTo("reportsWhereAnErrorHappenedAndNothingItSaid");
        assertThat(frames.getLast().get("lineno").intValue()).isPositive();
    }

    @Test
    void reportsAnErrorThatEndsAThreadAndStillPrintsIt(CapturedOutput output) throws Exception {
        startReportingTo(sentry.dsn());
        Thread thread = Thread.ofPlatform().name("Popescu").start(() -> {
            throw new IllegalStateException("Popescu");
        });

        assertThat(thread.join(Duration.ofSeconds(5))).isTrue();
        assertThat(sentry.next()).contains("IllegalStateException").doesNotContain("Popescu");
        assertThat(output.getErr()).contains("java.lang.IllegalStateException: Popescu");
    }

    /** Java stops writing it for an exception that is thrown very often. */
    @Test
    void reportsAnExceptionThatHasNoStackTrace() throws Exception {
        startReportingTo(sentry.dsn());
        var error = new NullPointerException();
        error.setStackTrace(new StackTraceElement[0]);

        log.error("Popescu", error);

        assertThat(sentry.next()).contains("NullPointerException").doesNotContain("stacktrace");
    }

    /** All it could say is the message. The library would mention the one it left out. */
    @Test
    void reportsNoErrorWithoutAnException() throws Exception {
        startReportingTo(sentry.dsn());

        log.error("Popescu");
        log.error("Popescu", new IllegalStateException());

        assertThat(sentry.next().lines())
                .hasSize(3)
                .last(InstanceOfAssertFactories.STRING)
                .contains("IllegalStateException");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void startsNothingWithoutAnAddress(String dsn) {
        startReportingTo(dsn);

        assertThat(Sentry.isEnabled()).isFalse();
        assertThat(ROOT.iteratorForAppenders()).toIterable().noneMatch(SentryAppender.class::isInstance);
    }

    @Test
    void refusesToStartWithAnAddressThatCannotWork() {
        assertThatIllegalArgumentException().isThrownBy(() -> startReportingTo("https://sentry.example/1"));
    }

    private static void startReportingTo(String dsn) {
        new ErrorReports(new ErrorReportProperties(dsn, "staging", "r42-1")).start();
    }
}
