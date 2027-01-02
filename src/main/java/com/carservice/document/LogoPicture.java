package com.carservice.document;

import com.carservice.shop.LogoSize;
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
 * Opens the logo of a shop for a document. It is always a small PNG that we have drawn ourselves, so anything else is
 * refused by its header: a file from outside could hold up the documents of all shops.
 */
final class LogoPicture {

    private static final Logger log = LoggerFactory.getLogger(LogoPicture.class);

    private LogoPicture() {}

    /** Empty for anything that cannot be shown. A document without a logo is better than none. */
    static Optional<BufferedImage> open(byte[] file) {
        ImageReader reader = ImageIO.getImageReadersByFormatName("png").next();
        try (var content = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
            reader.setInput(content, true, true);
            if (reader.getWidth(0) > LogoSize.MAX_WIDTH || reader.getHeight(0) > LogoSize.MAX_HEIGHT) {
                throw new IOException("The picture is too large. It has to be uploaded again");
            }
            return Optional.of(reader.read(0));
        } catch (IOException | RuntimeException e) {
            log.warn("A logo cannot be shown: {}", e.toString());
            return Optional.empty();
        } finally {
            reader.dispose();
        }
    }
}
