package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.TestFiles;
import java.nio.ByteBuffer;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LogoPictureTest {

    private static final int WIDTH_IN_PNG = 16;

    @ParameterizedTest
    @CsvSource({"40, 30", "625, 250"})
    void opensThePngThatWasDrawnWhenTheLogoWasUploaded(int width, int height) {
        assertThat(LogoPicture.open(TestFiles.picture("png", width, height))).hasValueSatisfying(logo -> {
            assertThat(logo.getWidth()).isEqualTo(width);
            assertThat(logo.getHeight()).isEqualTo(height);
        });
    }

    /** From before logos were drawn anew. They could still be anything. */
    @ParameterizedTest
    @CsvSource({"png, 626, 10", "png, 10, 251", "jpg, 40, 30"})
    void opensNoOtherPicture(String format, int width, int height) {
        assertThat(LogoPicture.open(TestFiles.picture(format, width, height))).isEmpty();
    }

    /** A document without a logo is better than none. */
    @Test
    void takesNothingFromAFileThatIsNoPicture() {
        assertThat(LogoPicture.open(new byte[0])).isEmpty();
        assertThat(LogoPicture.open(TestFiles.text("<svg/>"))).isEmpty();
        assertThat(LogoPicture.open(TestFiles.pdf())).isEmpty();
        assertThat(LogoPicture.open(Arrays.copyOf(TestFiles.png(), 20))).isEmpty();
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
}
