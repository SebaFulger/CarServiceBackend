package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.TestFiles;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LogoPictureTest {

    private static final int WIDTH_IN_PNG = 16;

    @Test
    void keepsASmallPictureAsItIs() {
        assertThat(LogoPicture.open(TestFiles.png())).hasValueSatisfying(logo -> assertSize(logo, 40, 30));
        assertThat(LogoPicture.open(TestFiles.jpeg())).hasValueSatisfying(logo -> assertSize(logo, 40, 30));
    }

    @ParameterizedTest
    @ValueSource(strings = {"png", "jpg"})
    void shrinksALargeOneAndKeepsItsShape(String format) {
        assertThat(LogoPicture.open(TestFiles.picture(format, 2000, 400)))
                .hasValueSatisfying(logo -> assertSize(logo, 625, 125));
        assertThat(LogoPicture.open(TestFiles.picture(format, 1, 2000)))
                .hasValueSatisfying(logo -> assertSize(logo, 1, 250));
    }

    /** A document without a logo is better than none. */
    @Test
    void takesNothingFromAFileThatIsNoPicture() {
        byte[] png = TestFiles.png();
        byte[] jpeg = TestFiles.jpeg();

        assertThat(LogoPicture.open(new byte[0])).isEmpty();
        assertThat(LogoPicture.open(TestFiles.text("<svg/>"))).isEmpty();
        assertThat(LogoPicture.open(TestFiles.pdf())).isEmpty();
        assertThat(LogoPicture.open(Arrays.copyOf(png, 20))).isEmpty();
        assertThat(LogoPicture.open(Arrays.copyOf(jpeg, 20))).isEmpty();
    }

    /** A few bytes that would take gigabytes once they are opened. */
    @Test
    void doesNotOpenAPictureThatSaysItIsHuge() {
        byte[] bomb = ByteBuffer.wrap(TestFiles.png())
                .putInt(WIDTH_IN_PNG, 60_000)
                .putInt(WIDTH_IN_PNG + 4, 60_000)
                .array();

        assertThat(LogoPicture.open(bomb)).isEmpty();
    }

    private static void assertSize(BufferedImage logo, int width, int height) {
        assertThat(logo.getWidth()).isEqualTo(width);
        assertThat(logo.getHeight()).isEqualTo(height);
    }
}
