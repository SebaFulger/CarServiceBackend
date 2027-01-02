package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.SentFiles;
import com.carservice.support.TestFiles;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PictureSizeTest {

    private static final HexFormat HEX = HexFormat.of();

    @Test
    void readsTheSizeOfRealPictures() {
        assertThat(ofJpeg(TestFiles.picture("jpg", 640, 48))).contains(new PictureSize(640, 48));
        assertThat(ofPng(TestFiles.picture("png", 640, 48))).contains(new PictureSize(640, 48));
    }

    /** Four bytes for each side. The picture itself is not even there. */
    @Test
    void believesAHugePngWithoutOpeningIt() {
        byte[] bomb = TestFiles.png();
        ByteBuffer.wrap(bomb).putInt(16, 2_000_000_000).putInt(20, 2_000_000_000);

        assertThat(ofPng(bomb)).contains(new PictureSize(2_000_000_000, 2_000_000_000));
    }

    /** Photos often have a small one in front, inside their first part. */
    @Test
    void takesTheSizeOfThePictureAndNotOfItsPreview() {
        String preview = "ffd8" + "ffc0" + "0011" + "08" + "0010" + "0010";
        String photo = "ffd8" + "ffe1" + "000d" + preview + "ffff" + "c2" + "0011" + "08" + "0bb8" + "0fa0";

        assertThat(ofJpeg(HEX.parseHex(photo))).contains(new PictureSize(4000, 3000));
    }

    @Test
    void findsNoSizeInWhatOnlyBeginsLikeAPicture() {
        assertThat(ofJpeg(HEX.parseHex("ffd8ffe0"))).isEmpty();
        assertThat(ofJpeg(Arrays.copyOf(HEX.parseHex("ffd8ffe0"), 1000))).isEmpty();
        assertThat(ofJpeg(HEX.parseHex("ffd8ffe10004000041c0"))).isEmpty();
        assertThat(ofPng(Arrays.copyOf(TestFiles.png(), 20))).isEmpty();
        assertThat(ofPng(
                        TestFiles.joined(Arrays.copyOf(TestFiles.png(), 8), TestFiles.text("something else entirely"))))
                .isEmpty();
    }

    @Test
    void takesNoSizeOfZeroOrLess() {
        byte[] flat = TestFiles.png();
        ByteBuffer.wrap(flat).putInt(16, 0);
        byte[] negative = TestFiles.png();
        ByteBuffer.wrap(negative).putInt(20, -5);

        assertThat(ofPng(flat)).isEmpty();
        assertThat(ofPng(negative)).isEmpty();
        assertThat(ofJpeg(HEX.parseHex("ffd8ffc000110800000fa0"))).isEmpty();
    }

    private static Optional<PictureSize> ofJpeg(byte[] content) {
        return PictureSize.of(SentFiles.of("image/jpeg", content), FileType.JPEG);
    }

    private static Optional<PictureSize> ofPng(byte[] content) {
        return PictureSize.of(SentFiles.of("image/png", content), FileType.PNG);
    }
}
