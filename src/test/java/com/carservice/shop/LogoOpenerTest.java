package com.carservice.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.storage.FileType;
import com.carservice.storage.PictureSize;
import com.carservice.support.SentFiles;
import com.carservice.support.TestFiles;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/** With a reader that is slow on purpose, because no file has to be. */
class LogoOpenerTest {

    private static final UUID SHOP = UUID.randomUUID();
    private static final PictureSize SIZE = new PictureSize(40, 30);
    private static final byte[] SMALL = {1, 2, 3};

    private final LogoPainter painter = mock();
    private final LogoOpener opener =
            new LogoOpener(painter, new LogoProperties(DataSize.ofMegabytes(1), 2000, Duration.ofMillis(200)));
    private final SentFile file = SentFiles.of("image/png", TestFiles.png());

    @Test
    void opensInAThreadOfItsOwn() throws IOException {
        var thread = new AtomicReference<Thread>();
        when(painter.redraw(TestFiles.png(), FileType.PNG, SIZE)).thenAnswer(call -> {
            thread.set(Thread.currentThread());
            return SMALL;
        });

        assertThat(open(SHOP)).isEqualTo(SMALL);

        assertThat(thread.get()).isNotEqualTo(Thread.currentThread());
        assertThat(thread.get().getName()).isEqualTo("logo");
    }

    /** More often than there are turns, so none of them is lost. */
    @Test
    void refusesWhatCannotBeOpened() throws IOException {
        when(painter.redraw(any(), any(), any()))
                .thenThrow(new IOException("not a picture"))
                .thenThrow(new IllegalArgumentException())
                .thenThrow(new OutOfMemoryError("as if the picture did not fit"))
                .thenReturn(SMALL);

        for (int i = 0; i < 3; i++) {
            assertRefused(SHOP, ErrorCode.FILE_NOT_ACCEPTED);
        }
        assertThat(open(SHOP)).isEqualTo(SMALL);
    }

    @Test
    void stopsAReaderThatTakesTooLongAndGivesItsTurnToTheNext() throws IOException {
        var reader = new AtomicReference<Thread>();
        when(painter.redraw(any(), any(), any()))
                .thenAnswer(call -> {
                    reader.set(Thread.currentThread());
                    Thread.sleep(Duration.ofMinutes(1));
                    return SMALL;
                })
                .thenReturn(SMALL);

        assertRefused(SHOP, ErrorCode.FILE_NOT_ACCEPTED);

        await().atMost(Duration.ofSeconds(5)).until(() -> !reader.get().isAlive());
        assertThat(open(SHOP)).isEqualTo(SMALL);
    }

    /** Otherwise the next one would start while this one still takes its memory and its processor. */
    @Test
    void keepsTheTurnOfAReaderThatDoesNotStopUntilItReallyHas() throws IOException {
        var stop = new CountDownLatch(1);
        when(painter.redraw(any(), any(), any()))
                .thenAnswer(call -> {
                    awaitWhateverHappens(stop);
                    return SMALL;
                })
                .thenReturn(SMALL);

        assertRefused(SHOP, ErrorCode.FILE_NOT_ACCEPTED);
        // The shop has only one turn. Another shop gets the second one.
        assertRefused(SHOP, ErrorCode.RATE_LIMITED);
        assertThat(open(UUID.randomUUID())).isEqualTo(SMALL);

        stop.countDown();
        assertThat(open(SHOP)).isEqualTo(SMALL);
    }

    private static void awaitWhateverHappens(CountDownLatch stop) {
        while (true) {
            try {
                stop.await();
                return;
            } catch (InterruptedException e) {
                // Like a reader that does not notice.
            }
        }
    }

    private byte[] open(UUID shop) {
        return opener.open(shop, file, FileType.PNG, SIZE);
    }

    private void assertRefused(UUID shop, ErrorCode code) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> open(shop))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
