package com.carservice.common.stream;

import java.io.EOFException;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Clock;
import java.time.Instant;

/** Stops writing to a client that reads for too long. Never closes the answer: half of it would look like all of it. */
public final class UntilDeadline extends FilterOutputStream {

    private final Clock clock;
    private final Instant deadline;

    public UntilDeadline(OutputStream file, Clock clock, Instant deadline) {
        super(file);
        this.clock = clock;
        this.deadline = deadline;
    }

    @Override
    public void write(int single) throws IOException {
        requireTime();
        out.write(single);
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
        requireTime();
        out.write(bytes, offset, length);
    }

    @Override
    public void close() throws IOException {
        flush();
    }

    private void requireTime() throws EOFException {
        if (clock.instant().isAfter(deadline)) {
            throw new EOFException("The client takes too long to read an answer");
        }
    }
}
