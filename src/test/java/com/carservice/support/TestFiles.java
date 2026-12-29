package com.carservice.support;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** Files as people send them. Made here, so that the repository has none. */
public final class TestFiles {

    private TestFiles() {}

    public static byte[] jpeg() {
        return picture("jpg", 40, 30);
    }

    public static byte[] png() {
        return picture("png", 40, 30);
    }

    public static byte[] pdf() {
        return text("%PDF-1.7\n1 0 obj << /Type /Catalog >> endobj\n%%EOF");
    }

    /** @param format jpg or png */
    public static byte[] picture(String format, int width, int height) {
        var bytes = new ByteArrayOutputStream();
        try {
            ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    public static byte[] text(String content) {
        return content.getBytes(StandardCharsets.UTF_8);
    }

    /** A real file of this many bytes: programs that show pictures ignore what comes after the end. */
    public static byte[] jpegOf(int size) {
        return Arrays.copyOf(jpeg(), size);
    }

    /** One file followed by another. */
    public static byte[] joined(byte[] first, byte[] second) {
        byte[] both = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }
}
