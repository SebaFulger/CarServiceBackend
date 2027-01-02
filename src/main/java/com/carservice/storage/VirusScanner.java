package com.carservice.storage;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.storage.ScannerProperties.Scanner;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Asks clamd about a file. Whatever goes wrong, the file has not been scanned, and is refused. */
@Component
class VirusScanner {

    private static final Logger log = LoggerFactory.getLogger(VirusScanner.class);
    private static final byte[] COMMAND = "zINSTREAM\0".getBytes(StandardCharsets.US_ASCII);
    private static final int PART_SIZE = 16 * 1024;
    private static final int LONGEST_ANSWER = 1024;

    private final ScannerProperties settings;

    VirusScanner(ScannerProperties settings) {
        this.settings = settings;
        if (settings.scanner() == Scanner.NONE) {
            log.warn("Files are stored without a scan for viruses, because APP_SCANNER is none");
        }
    }

    boolean isConfigured() {
        return settings.scanner() != null;
    }

    /** @throws ApiException with FILE_NOT_ACCEPTED or UPLOADS_UNAVAILABLE */
    void requireClean(SentFile file) {
        if (settings.scanner() == Scanner.NONE) {
            return;
        }
        String answer = ask(file);
        if (answer.endsWith(" FOUND")) {
            log.warn("Refused a file: {}", answer);
            throw new ApiException(ErrorCode.FILE_NOT_ACCEPTED);
        }
        if (!answer.equals("stream: OK")) {
            log.warn("The virus scanner could not scan a file: {}", answer);
            throw new ApiException(ErrorCode.UPLOADS_UNAVAILABLE);
        }
    }

    private String ask(SentFile file) {
        try (var socket = new Socket()) {
            return TimeLimit.within(settings.scannerTimeout(), () -> talk(socket, file));
        } catch (Exception e) {
            log.warn("The virus scanner does not answer: {}", e.toString());
            throw new ApiException(ErrorCode.UPLOADS_UNAVAILABLE);
        }
    }

    /** The file goes in parts, each after its length. A length of zero ends it. */
    private String talk(Socket socket, SentFile file) throws IOException {
        socket.connect(new InetSocketAddress(settings.scannerHost(), settings.scannerPort()));
        var out = new DataOutputStream(socket.getOutputStream());
        out.write(COMMAND);
        try (InputStream content = file.open()) {
            byte[] part = new byte[PART_SIZE];
            for (int read = content.read(part); read >= 0; read = content.read(part)) {
                out.writeInt(read);
                out.write(part, 0, read);
            }
        }
        out.writeInt(0);
        out.flush();
        byte[] answer = socket.getInputStream().readNBytes(LONGEST_ANSWER);
        return new String(answer, StandardCharsets.US_ASCII).replace("\0", "").strip();
    }
}
