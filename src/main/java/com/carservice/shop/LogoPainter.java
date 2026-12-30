package com.carservice.shop;

import com.carservice.storage.FileType;
import com.carservice.storage.PictureSize;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.stereotype.Component;

/**
 * Draws a logo anew, so that only its pixels are left of a file from outside: nothing in it can reach whoever opens the
 * logo later, and neither does what a camera has written into it.
 */
@Component
class LogoPainter {

    /**
     * Stops soon after its thread is interrupted.
     *
     * @param claimed the size in the header, which is what the memory for the picture was judged by
     * @return a PNG within {@link LogoSize}
     * @throws IOException if it cannot be opened, or is larger than it says
     */
    byte[] redraw(byte[] file, FileType type, PictureSize claimed) throws IOException {
        ImageReader reader =
                ImageIO.getImageReadersByMIMEType(type.contentType()).next();
        try (var content = new StoppableInput(file)) {
            reader.setInput(content, true, true);
            if (reader.getWidth(0) > claimed.width() || reader.getHeight(0) > claimed.height()) {
                throw new IOException("The picture is larger than its header says");
            }
            BufferedImage picture = reader.read(0);
            stopIfInterrupted();
            return pngOf(shrink(picture));
        } finally {
            reader.dispose();
        }
    }

    /** Never by more than half at once, which would leave out some of the pixels. */
    private static BufferedImage shrink(BufferedImage picture) {
        BufferedImage smaller = picture;
        double scale;
        do {
            scale = scaleOf(smaller);
            double step = Math.max(scale, 0.5);
            smaller = resize(smaller, scaled(smaller.getWidth(), step), scaled(smaller.getHeight(), step));
        } while (scale < 0.5);
        return smaller;
    }

    private static double scaleOf(BufferedImage picture) {
        double toWidth = (double) LogoSize.MAX_WIDTH / picture.getWidth();
        double toHeight = (double) LogoSize.MAX_HEIGHT / picture.getHeight();
        return Math.min(1, Math.min(toWidth, toHeight));
    }

    private static int scaled(int pixels, double scale) {
        return (int) Math.max(1, Math.round(pixels * scale));
    }

    private static BufferedImage resize(BufferedImage picture, int width, int height) {
        boolean transparent = picture.getColorModel().hasAlpha();
        var smaller = new BufferedImage(
                width, height, transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D canvas = smaller.createGraphics();
        canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        canvas.drawImage(picture, 0, 0, width, height, null);
        canvas.dispose();
        return smaller;
    }

    private static byte[] pngOf(BufferedImage picture) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            ImageIO.write(picture, "png", output);
        }
        return bytes.toByteArray();
    }

    private static void stopIfInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException();
        }
    }

    /**
     * How long a picture takes depends on how much there is to read: its pixels are limited. The readers of Java have a
     * way to stop them, but the one for JPEG refuses it to other threads.
     */
    private static final class StoppableInput extends MemoryCacheImageInputStream {

        StoppableInput(byte[] file) {
            super(new ByteArrayInputStream(file));
        }

        @Override
        public int read() throws IOException {
            stopIfInterrupted();
            return super.read();
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            stopIfInterrupted();
            return super.read(buffer, offset, length);
        }
    }
}
