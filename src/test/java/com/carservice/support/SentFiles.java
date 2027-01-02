package com.carservice.support;

import com.carservice.common.web.SentFile;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/** A file as the API has it once it has arrived, for tests without a request. */
public final class SentFiles {

    private SentFiles() {}

    public static SentFile of(String claimedType, byte[] content) {
        try {
            return SentFile.receive(new ByteArrayInputStream(content), claimedType, Integer.MAX_VALUE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
