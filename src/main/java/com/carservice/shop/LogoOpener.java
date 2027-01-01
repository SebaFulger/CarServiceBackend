package com.carservice.shop;

import com.carservice.common.Turns;
import com.carservice.common.Turns.Turn;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.storage.FileType;
import com.carservice.storage.PictureSize;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Opens logos, the only files from outside that the API opens at all (ADR 0008). One that takes its time, on purpose or
 * not, can hold up a few other logos and nothing else.
 */
@Component
class LogoOpener {

    private static final Logger log = LoggerFactory.getLogger(LogoOpener.class);

    private static final int AT_ONCE = 2;
    private static final int PER_SHOP = 1;
    private static final Duration TURN_TIMEOUT = Duration.ofSeconds(2);

    private final LogoPainter painter;
    private final LogoProperties settings;
    private final Turns turns = new Turns(AT_ONCE, PER_SHOP, TURN_TIMEOUT);

    LogoOpener(LogoPainter painter, LogoProperties settings) {
        this.painter = painter;
        this.settings = settings;
    }

    /**
     * @return our own small PNG of it
     * @throws ApiException with FILE_NOT_ACCEPTED if it cannot be opened in time, or RATE_LIMITED while others are
     */
    byte[] open(UUID shopId, SentFile file, FileType type, PictureSize claimed) {
        // All of it now, because the file is gone as soon as the request is over, and its reader may not be.
        byte[] content = contentOf(file);
        var picture = new FutureTask<>(() -> painter.redraw(content, type, claimed));
        start(picture, turns.take(shopId));
        try {
            return picture.get(settings.openTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            // Without its message, which could quote the file.
            log.warn("A logo cannot be opened: {}", e.getCause().getClass().getName());
            throw new ApiException(ErrorCode.FILE_NOT_ACCEPTED);
        } catch (TimeoutException e) {
            log.warn("A logo was not open after {}", settings.openTimeout());
            throw new ApiException(ErrorCode.FILE_NOT_ACCEPTED);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.UPLOADS_UNAVAILABLE);
        } finally {
            picture.cancel(true);
        }
    }

    /**
     * In a thread of its own. It ends the turn itself, when it has really stopped: that can be later than its answer is
     * waited for. Not a virtual one, because it calculates and would keep the others from running.
     */
    private static void start(FutureTask<byte[]> picture, Turn turn) {
        Runnable work = () -> {
            try (turn) {
                picture.run();
            }
        };
        try {
            Thread.ofPlatform().name("logo").daemon().start(work);
        } catch (OutOfMemoryError e) {
            // The system has no thread left. Nobody else would end the turn.
            turn.close();
            throw e;
        }
    }

    private static byte[] contentOf(SentFile file) {
        try (InputStream content = file.open()) {
            return content.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
