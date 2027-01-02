package com.carservice.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.ClosedChannelException;
import java.util.Arrays;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SentFileTest {

    private static final int LIMIT = 100_000;

    @Test
    void givesEachReaderTheWholeFile() throws IOException {
        byte[] content = random(LIMIT);
        try (SentFile file = receive(content);
                InputStream first = file.open();
                InputStream second = file.open()) {
            assertThat(first.readNBytes(3)).isEqualTo(Arrays.copyOf(content, 3));
            assertThat(second.readAllBytes()).isEqualTo(content);
            assertThat(first.read()).isEqualTo(content[3] & 0xFF);
            assertThat(first.available()).isEqualTo(LIMIT - 4);
            assertThat(first.readAllBytes()).isEqualTo(Arrays.copyOfRange(content, 4, LIMIT));
            assertThat(first.read()).isEqualTo(-1);
            assertThat(file.size()).isEqualTo(LIMIT);
        }
    }

    /** Otherwise photos of people's cars would stay on the disk of an API that was killed. */
    @Test
    void hasNoNameThatCouldOutliveIt() throws IOException {
        Set<File> before = temporaryFiles();
        try (SentFile file = receive(random(LIMIT))) {
            assertThat(temporaryFiles()).isEqualTo(before);
            assertThat(file.size()).isEqualTo(LIMIT);
        }
    }

    @Test
    void stopsReadingWhatIsTooLarge() throws IOException {
        var endless = new InputStream() {
            @Override
            public int read() {
                return 'x';
            }
        };
        try (SentFile file = SentFile.receive(endless, "image/png", LIMIT)) {
            assertThat(file.size()).isBetween(LIMIT + 1, LIMIT + 20_000);
        }
    }

    @Test
    void isGoneWithTheRequest() throws IOException {
        SentFile file = receive(random(10));
        InputStream content = file.open();
        file.close();

        assertThatExceptionOfType(ClosedChannelException.class).isThrownBy(content::read);
    }

    private static SentFile receive(byte[] content) throws IOException {
        return SentFile.receive(new ByteArrayInputStream(content), "image/png", LIMIT);
    }

    private static byte[] random(int size) {
        byte[] content = new byte[size];
        new Random(7).nextBytes(content);
        return content;
    }

    private static Set<File> temporaryFiles() {
        File[] files =
                new File(System.getProperty("java.io.tmpdir")).listFiles((folder, name) -> name.startsWith("upload"));
        return Set.of(files);
    }
}
