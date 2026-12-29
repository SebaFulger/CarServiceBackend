package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.storage.ScannerProperties.Scanner;
import com.carservice.support.FakeClamd;
import com.carservice.support.SentFiles;
import com.carservice.support.SilentServer;
import com.carservice.support.TestFiles;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class VirusScannerTest {

    /** Whoever answers at all gets as long as a busy machine needs. */
    private static final Duration GENEROUS = Duration.ofSeconds(30);

    /** Several parts, and more than a connection holds while nobody reads. */
    private static final int LARGE = 8 * 1024 * 1024;

    private final FakeClamd clamd = new FakeClamd();
    private final VirusScanner scanner = scannerAt(clamd.port(), GENEROUS);

    @AfterEach
    void stop() {
        clamd.close();
    }

    @Test
    void letsACleanFilePass() {
        scanner.requireClean(file(TestFiles.jpegOf(LARGE)));

        assertThat(clamd.scanned()).isEqualTo(1);
    }

    /** At the very end, so that all of it has to arrive. */
    @Test
    void refusesAFileWithAVirus() {
        assertRefused(
                ErrorCode.FILE_NOT_ACCEPTED,
                scanner,
                TestFiles.joined(TestFiles.jpegOf(LARGE), TestFiles.text("VIRUS")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "stream: OK ERROR", "INSTREAM size limit exceeded. ERROR", "stream: ok"})
    void takesNothingButAClearAnswer(String answer) {
        clamd.whileAnswering(answer, () -> assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, scanner, TestFiles.jpeg()));
    }

    @Test
    void refusesEverythingWhileNobodyAnswers() {
        clamd.close();
        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, scanner, TestFiles.jpeg());
    }

    @Test
    void doesNotWaitForAScannerThatHangs() {
        try (var hanging = new SilentServer()) {
            assertTimeoutPreemptively(
                    Duration.ofSeconds(5),
                    () -> assertRefused(
                            ErrorCode.UPLOADS_UNAVAILABLE,
                            scannerAt(hanging.port(), Duration.ofSeconds(1)),
                            TestFiles.jpegOf(LARGE)));
        }
    }

    @Test
    void asksNobodyIfThereIsToBeNoScan() {
        var none = new VirusScanner(new ScannerProperties(Scanner.NONE, null, clamd.port(), Duration.ofSeconds(1)));

        none.requireClean(file(TestFiles.text("VIRUS")));

        assertThat(none.isConfigured()).isTrue();
        assertThat(clamd.scanned()).isZero();
    }

    private static VirusScanner scannerAt(int port, Duration timeout) {
        return new VirusScanner(new ScannerProperties(Scanner.CLAMAV, "localhost", port, timeout));
    }

    private static SentFile file(byte[] content) {
        return SentFiles.of("image/jpeg", content);
    }

    private static void assertRefused(ErrorCode code, VirusScanner scanner, byte[] content) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> scanner.requireClean(file(content)))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
