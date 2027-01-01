package com.carservice.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.within;

import com.carservice.storage.FileType;
import com.carservice.storage.PictureSize;
import com.carservice.support.TestFiles;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class LogoPainterTest {

    private static final PictureSize LARGEST = new PictureSize(2000, 2000);

    private final LogoPainter painter = new LogoPainter();

    @AfterEach
    void goOn() {
        Thread.interrupted();
    }

    @ParameterizedTest
    @CsvSource({
        "2000, 2000, 250, 250",
        "2000, 400, 625, 125",
        "1, 2000, 1, 250",
        "625, 250, 625, 250",
        "1249, 499, 625, 250",
        "40, 30, 40, 30"
    })
    void drawsASmallPngOfTheSameShape(int width, int height, int smallWidth, int smallHeight) throws IOException {
        for (FileType type : new FileType[] {FileType.PNG, FileType.JPEG}) {
            BufferedImage logo = open(painter.redraw(picture(type, width, height), type, LARGEST));

            assertThat(logo.getWidth()).isEqualTo(smallWidth);
            assertThat(logo.getHeight()).isEqualTo(smallHeight);
        }
    }

    @ParameterizedTest
    @CsvSource({"40", "2000"})
    void keepsColoursAndWhatIsTransparent(int size) throws IOException {
        var picture = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D canvas = picture.createGraphics();
        canvas.setColor(new Color(200, 30, 60));
        canvas.fillRect(0, 0, size / 2, size);
        canvas.dispose();

        BufferedImage logo = open(painter.redraw(TestFiles.png(picture), FileType.PNG, LARGEST));

        var red = new Color(logo.getRGB(logo.getWidth() / 4, logo.getHeight() / 2), true);
        assertThat(red.getAlpha()).isEqualTo(255);
        assertThat(red.getRed()).isCloseTo(200, within(2));
        assertThat(red.getBlue()).isCloseTo(60, within(2));
        assertThat(logo.getRGB(logo.getWidth() * 3 / 4, logo.getHeight() / 2) >>> 24)
                .isZero();
    }

    /** Cameras write into a photo where it was taken, and by whom. */
    @Test
    void keepsNothingOfTheFileButItsPixels() throws IOException {
        byte[] photo = TestFiles.withExif(TestFiles.jpeg(), "Str. Horea 5, foto Dan Rus");

        byte[] logo = painter.redraw(photo, FileType.JPEG, LARGEST);

        assertThat(new String(photo, StandardCharsets.ISO_8859_1)).contains("Exif", "foto Dan Rus");
        assertThat(new String(logo, StandardCharsets.ISO_8859_1)).doesNotContain("Exif", "Horea", "Dan Rus");
    }

    /** The header is fine, and the rest is missing. */
    @ParameterizedTest
    @EnumSource(names = {"PNG", "JPEG"})
    void refusesWhatCannotBeOpened(FileType type) {
        byte[] broken = Arrays.copyOf(picture(type, 40, 30), type == FileType.PNG ? 45 : 300);

        assertThatIOException().isThrownBy(() -> painter.redraw(broken, type, LARGEST));
    }

    @Test
    void refusesAPictureThatIsLargerThanItsHeaderSays() {
        assertThatIOException()
                .isThrownBy(() -> painter.redraw(TestFiles.png(), FileType.PNG, new PictureSize(39, 30)))
                .withMessageContaining("larger");
        assertThatIOException()
                .isThrownBy(() -> painter.redraw(TestFiles.png(), FileType.PNG, new PictureSize(40, 29)))
                .withMessageContaining("larger");
    }

    @ParameterizedTest
    @EnumSource(names = {"PNG", "JPEG"})
    void stopsReadingOnceItIsInterrupted(FileType type) throws IOException {
        byte[] file = picture(type, 40, 30);
        assertThat(painter.redraw(file, type, LARGEST)).isNotEmpty();
        Thread.currentThread().interrupt();

        assertThatIOException().isThrownBy(() -> painter.redraw(file, type, LARGEST));
    }

    private static byte[] picture(FileType type, int width, int height) {
        return TestFiles.picture(type == FileType.PNG ? "png" : "jpg", width, height);
    }

    private static BufferedImage open(byte[] png) throws IOException {
        assertThat(png).startsWith(0x89, 'P', 'N', 'G');
        return ImageIO.read(new ByteArrayInputStream(png));
    }
}
