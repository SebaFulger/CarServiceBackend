package com.carservice.storage;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * What looks for viruses in a file before it is stored: APP_SCANNER and APP_SCANNER_HOST.
 *
 * @param scanner null if nobody has decided, and then uploads are off
 * @param scannerTimeout for one file
 */
@Validated
@ConfigurationProperties("app")
record ScannerProperties(
        @Nullable Scanner scanner,
        @Nullable String scannerHost,
        @Positive int scannerPort,
        @NotNull Duration scannerTimeout) {

    enum Scanner {
        CLAMAV,
        /** Files are stored without a scan. */
        NONE
    }

    @AssertTrue(message = "Set APP_SCANNER_HOST, see README.md")
    boolean isScannerReachable() {
        return scanner != Scanner.CLAMAV || StringUtils.hasText(scannerHost);
    }
}
