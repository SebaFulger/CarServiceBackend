package com.carservice.shop;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.storage.FileStorage;
import com.carservice.storage.FileType;
import com.carservice.storage.StoredFile;
import com.carservice.support.SentFiles;
import com.carservice.support.TestFiles;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.util.unit.DataSize;

class LogoUploadServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final int MAX_BYTES = 100_000;

    private final FileStorage files = mock();
    private final ShopService shops = mock();
    private final LogoUploadService service =
            new LogoUploadService(files, shops, new LogoProperties(DataSize.ofBytes(MAX_BYTES), 200));

    @ParameterizedTest
    @CsvSource({"200, 200", "1, 200", "200, 1"})
    void storesAPictureUpToTheLimit(int width, int height) {
        SentFile logo = SentFiles.of("image/png", TestFiles.picture("png", width, height));
        var stored = new StoredFile(UUID.randomUUID(), "shop/file", Instant.EPOCH);
        when(files.store(ME.shopId(), logo, FileType.PNG)).thenReturn(stored);

        service.upload(ME, logo);

        verify(shops).changeLogo(ME, stored);
    }

    @ParameterizedTest
    @CsvSource({"201, 1", "1, 201"})
    void refusesAPictureWithTooManyPixels(int width, int height) {
        assertRefused(ErrorCode.FILE_NOT_ACCEPTED, "image/png", TestFiles.picture("png", width, height));
        assertRefused(ErrorCode.FILE_NOT_ACCEPTED, "image/jpeg", TestFiles.picture("jpg", width, height));
    }

    @Test
    void refusesWhatIsTooLargeOrHasNoSize() {
        assertRefused(ErrorCode.PAYLOAD_TOO_LARGE, "image/jpeg", TestFiles.jpegOf(MAX_BYTES + 1));
        assertRefused(ErrorCode.FILE_NOT_ACCEPTED, "image/jpeg", new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
        assertRefused(ErrorCode.FILE_NOT_ACCEPTED, "image/png", TestFiles.jpeg());
    }

    @Test
    void saysFirstThatUploadsAreOff() {
        doThrow(new ApiException(ErrorCode.UPLOADS_UNAVAILABLE)).when(files).requireOpen();

        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, "image/png", new byte[0]);
    }

    private void assertRefused(ErrorCode code, String contentType, byte[] content) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.upload(ME, SentFiles.of(contentType, content)))
                .extracting(ApiException::code)
                .isEqualTo(code);
        verify(files, never()).store(any(), any(), any());
    }
}
