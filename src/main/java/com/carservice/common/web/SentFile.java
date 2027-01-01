package com.carservice.common.web;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * A file as someone sent it. It waits in the temporary folder and is never in memory as a whole. The system removes its
 * name as soon as it is open, so nothing is left of it when the request is over, or if the API is killed.
 */
public final class SentFile implements Closeable {

    private static final int BUFFER_SIZE = 16 * 1024;

    private final FileChannel content;
    private final String claimedType;
    private int size;

    private SentFile(FileChannel content, String claimedType) {
        this.content = content;
        this.claimedType = claimedType;
    }

    /** Stops reading as soon as there is more than allowed, and is then larger than that. */
    public static SentFile receive(InputStream body, String claimedType, int maxBytes) throws IOException {
        Path place = Files.createTempFile("upload", null);
        FileChannel content = FileChannel.open(
                place, StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.DELETE_ON_CLOSE);
        var file = new SentFile(content, claimedType);
        try {
            file.write(body, maxBytes);
            return file;
        } catch (IOException | RuntimeException e) {
            file.close();
            throw e;
        }
    }

    private void write(InputStream body, int maxBytes) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        for (int read = body.read(buffer); read >= 0; read = body.read(buffer)) {
            var part = ByteBuffer.wrap(buffer, 0, read);
            while (part.hasRemaining()) {
                content.write(part);
            }
            size += read;
            if (size > maxBytes) {
                return;
            }
        }
    }

    /** What its sender calls it, such as image/jpeg. Proves nothing. */
    public String claimedType() {
        return claimedType;
    }

    public int size() {
        return size;
    }

    /** Each one starts at the beginning, whatever the others have read. */
    public InputStream open() {
        return new Reader();
    }

    @Override
    public void close() throws IOException {
        content.close();
    }

    private final class Reader extends InputStream {

        private int position;

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            int read = content.read(ByteBuffer.wrap(buffer, offset, length), position);
            position += Math.max(read, 0);
            return read;
        }

        @Override
        public int available() {
            return size - position;
        }
    }
}
