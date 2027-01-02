package com.carservice.storage;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.HexFormat;
import org.springframework.util.MimeType;

/** What may be stored (ADR 0008). Browsers show these as what they are called, so nothing in them runs as a page. */
public enum FileType {
    JPEG("image/jpeg", "ffd8ff"),
    PNG("image/png", "89504e470d0a1a0a"),
    /** The text %PDF- */
    PDF("application/pdf", "255044462d");

    private final MimeType contentType;
    private final byte[] firstBytes;

    FileType(String contentType, String firstBytes) {
        this.contentType = MimeType.valueOf(contentType);
        this.firstBytes = HexFormat.of().parseHex(firstBytes);
    }

    /**
     * The first bytes decide. What the sender calls the file only has to agree with them, and its name says nothing.
     *
     * @throws ApiException with FILE_NOT_ACCEPTED if they do not agree
     */
    public static FileType of(SentFile file) {
        MimeType claimed = MimeType.valueOf(file.claimedType());
        return Arrays.stream(values())
                .filter(type -> type.contentType.equalsTypeAndSubtype(claimed) && type.isStartOf(file))
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.FILE_NOT_ACCEPTED));
    }

    private boolean isStartOf(SentFile file) {
        try (InputStream content = file.open()) {
            return Arrays.equals(content.readNBytes(firstBytes.length), firstBytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String contentType() {
        return contentType.toString();
    }
}
