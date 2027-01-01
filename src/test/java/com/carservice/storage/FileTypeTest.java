package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.support.SentFiles;
import com.carservice.support.TestFiles;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class FileTypeTest {

    @Test
    void knowsAFileByItsFirstBytes() {
        assertThat(typeOf("image/jpeg", TestFiles.jpeg())).isEqualTo(FileType.JPEG);
        assertThat(typeOf("image/png", TestFiles.png())).isEqualTo(FileType.PNG);
        assertThat(typeOf("application/pdf", TestFiles.pdf())).isEqualTo(FileType.PDF);
        assertThat(typeOf("image/JPEG; charset=utf-8", TestFiles.jpeg())).isEqualTo(FileType.JPEG);
    }

    @Test
    void refusesAFileThatIsNotWhatItsSenderCallsIt() {
        assertRefused("image/jpeg", TestFiles.png());
        assertRefused("image/png", TestFiles.pdf());
        assertRefused("application/pdf", TestFiles.text(" %PDF-1.7"));
        assertRefused("image/png", Arrays.copyOf(TestFiles.png(), 7));
        assertRefused("image/jpeg", new byte[0]);
        assertRefused("image/svg+xml", TestFiles.text("<svg/>"));
    }

    /** What the storage is told, and so what a browser is told. */
    @Test
    void isShownAsOneOfThreeTypes() {
        assertThat(Arrays.stream(FileType.values()).map(FileType::contentType))
                .containsExactly("image/jpeg", "image/png", "application/pdf");
    }

    private static FileType typeOf(String claimed, byte[] content) {
        return FileType.of(SentFiles.of(claimed, content));
    }

    private static void assertRefused(String claimed, byte[] content) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> typeOf(claimed, content))
                .extracting(ApiException::code)
                .isEqualTo(ErrorCode.FILE_NOT_ACCEPTED);
    }
}
