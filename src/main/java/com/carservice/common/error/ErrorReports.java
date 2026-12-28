package com.carservice.common.error;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import com.carservice.common.web.RequestIdFilter;
import io.sentry.Sentry;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.logback.SentryAppender;
import io.sentry.protocol.SentryException;
import io.sentry.protocol.SentryStackFrame;
import io.sentry.protocol.SentryStackTrace;
import jakarta.annotation.PostConstruct;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Tells Sentry where an error happened. What it said stays in the log, because messages quote what people typed.
 *
 * <p>Each report is a new one with only what is copied here, so a new version of the library cannot add to it.
 */
@Component
class ErrorReports {

    private final ErrorReportProperties settings;

    ErrorReports(ErrorReportProperties settings) {
        this.settings = settings;
    }

    @PostConstruct
    void start() {
        if (StringUtils.hasText(settings.dsn())) {
            startSentry(settings.dsn());
            reportLoggedErrors();
        }
    }

    /**
     * The appender would do this by itself, but it hides a wrong address and lets the environment add to what is sent.
     * Once Sentry runs, the appender leaves it as it is.
     */
    private void startSentry(String dsn) {
        var options = new SentryOptions();
        options.setDsn(dsn);
        options.setEnvironment(settings.environment());
        options.setRelease(settings.release());
        options.setSendClientReports(false);
        // Sentry takes the place of Java's own handler, which prints the error.
        options.setPrintUncaughtStackTrace(true);
        options.setBeforeSend((event, hint) -> whereItHappened(event));
        Sentry.init(options);
    }

    private static void reportLoggedErrors() {
        var log = (LoggerContext) LoggerFactory.getILoggerFactory();
        var appender = new SentryAppender();
        appender.setContext(log);
        appender.setMinimumBreadcrumbLevel(Level.OFF);
        appender.start();
        log.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender);
    }

    /** @return null, so nothing is sent, for an error without an exception: there is only a message. */
    private static @Nullable SentryEvent whereItHappened(SentryEvent event) {
        List<SentryException> exceptions = event.getExceptions();
        if (exceptions == null) {
            return null;
        }
        var report = new SentryEvent(event.getTimestamp());
        // An uncaught exception waits until the report with this id has left.
        report.setEventId(event.getEventId());
        report.setPlatform(event.getPlatform());
        report.setEnvironment(event.getEnvironment());
        report.setRelease(event.getRelease());
        report.setExceptions(
                exceptions.stream().map(ErrorReports::withoutMessage).toList());
        report.setTag(RequestIdFilter.LOG_KEY, MDC.get(RequestIdFilter.LOG_KEY));
        return report;
    }

    /** Causes and suppressed exceptions are in the same list. */
    private static SentryException withoutMessage(SentryException exception) {
        var copy = new SentryException();
        copy.setModule(exception.getModule());
        copy.setType(exception.getType());
        SentryStackTrace stackTrace = exception.getStacktrace();
        if (stackTrace != null && stackTrace.getFrames() != null) {
            copy.setStacktrace(new SentryStackTrace(
                    stackTrace.getFrames().stream().map(ErrorReports::line).toList()));
        }
        return copy;
    }

    private static SentryStackFrame line(SentryStackFrame frame) {
        var copy = new SentryStackFrame();
        copy.setModule(frame.getModule());
        copy.setFunction(frame.getFunction());
        copy.setFilename(frame.getFilename());
        copy.setLineno(frame.getLineno());
        return copy;
    }
}
