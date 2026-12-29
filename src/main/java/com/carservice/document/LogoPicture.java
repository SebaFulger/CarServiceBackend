package com.carservice.document;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Optional;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Opens the logo of a shop, which is a file from outside. Only its pixels go into a document: nothing in the file can
 * reach whoever opens the document, and neither does what a camera has written into it.
 */
final class LogoPicture {

    private static final Logger log = LoggerFactory.getLogger(LogoPicture.class);

    /** Uploads allow less. This holds for whatever the storage gives back, and keeps one picture under 64 MB. */
    private static final int MOST_PIXELS = 16_000_000;

    /** Sharp enough for paper at the size that {@link ReportPdf} gives it. */
    private static final int WIDTH = 625;

    private static final int HEIGHT = 250;
    private static final byte FIRST_OF_PNG = (byte) 0x89;

    private LogoPicture() {}

    /** Empty for anything that cannot be shown. A document without a logo is better than none. */
    static Optional<BufferedImage> open(byte[] file) {
        boolean png = file.length > 0 && file[0] == FIRST_OF_PNG;
        ImageReader reader =
                ImageIO.getImageReadersByFormatName(png ? "png" : "jpeg").next();
        try (var content = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
            reader.setInput(content, true, true);
            if ((long) reader.getWidth(0) * reader.getHeight(0) > MOST_PIXELS) {
                throw new IOException("The picture is too large");
            }
            return Optional.of(shrink(reader.read(0)));
        } catch (IOException | RuntimeException e) {
            log.warn("A logo cannot be shown: {}", e.toString());
            return Optional.empty();
        } finally {
            reader.dispose();
        }
    }

    /** Never by more than half at once, which would leave out some of the pixels. */
    private static BufferedImage shrink(BufferedImage picture) {
        BufferedImage smaller = picture;
        double scale = scaleOf(smaller);
        while (scale < 1) {
            double step = Math.max(scale, 0.5);
            smaller = resize(smaller, (int) Math.max(1, Math.round(smaller.getWidth() * step)), (int)
                    Math.max(1, Math.round(smaller.getHeight() * step)));
            scale = step == scale ? 1 : scaleOf(smaller);
        }
        return smaller;
    }

    private static double scaleOf(BufferedImage picture) {
        return Math.min((double) WIDTH / picture.getWidth(), (double) HEIGHT / picture.getHeight());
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
}
