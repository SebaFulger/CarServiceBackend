package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.storage.FileStorage;
import com.carservice.support.PdfFile;
import com.carservice.support.TestFiles;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class ReportServiceTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.READ_ONLY);
    private static final UUID CAR = UUID.randomUUID();
    private static final String LOGO = "shop/logo";
    private static final DataSize ONE_MEGABYTE = DataSize.ofMegabytes(1);
    private static final Duration LOGO_TIMEOUT = Duration.ofSeconds(2);

    private final ReportReader reader = mock();
    private final FileStorage files = mock();
    private final ReportService service = new ReportService(
            reader,
            files,
            new DocumentTexts(),
            new PdfFonts(),
            new DocumentProperties(
                    1, 1, 1, 1, Duration.ofMinutes(5), Duration.ofMillis(10), LOGO_TIMEOUT, ONE_MEGABYTE),
            Clock.systemUTC());

    @BeforeEach
    void storeACarOfAShopWithALogo() {
        Report report = Reports.history(null, Reports.job("Frâne"));
        when(reader.history(ME.shopId(), CAR))
                .thenReturn(new Report(
                        report.title(),
                        report.shop(),
                        LOGO,
                        report.madeOn(),
                        report.car(),
                        null,
                        report.jobs(),
                        false));
    }

    @Test
    void speaksTheLanguageOfTheShopUnlessSomeoneAsksForAnother() {
        assertThat(PdfFile.of(service.history(ME, CAR, null)).text()).contains("Istoric service");
        assertThat(PdfFile.of(service.history(ME, CAR, Language.EN)).text()).contains("Service history");
    }

    /** Also one from before, which is still the file that somebody sent. */
    @Test
    void goesWithoutALogoThatIsMissingBrokenOrNotOurs() {
        assertThat(PdfFile.of(service.history(ME, CAR, null)).pictures()).isZero();

        when(files.read(LOGO, ONE_MEGABYTE, LOGO_TIMEOUT)).thenReturn(Optional.of(TestFiles.text("<svg/>")));
        assertThat(PdfFile.of(service.history(ME, CAR, null)).pictures()).isZero();

        when(files.read(LOGO, ONE_MEGABYTE, LOGO_TIMEOUT))
                .thenReturn(Optional.of(TestFiles.picture("png", 2000, 2000)));
        assertThat(PdfFile.of(service.history(ME, CAR, null)).pictures()).isZero();

        when(files.read(LOGO, ONE_MEGABYTE, LOGO_TIMEOUT)).thenReturn(Optional.of(TestFiles.png()));
        assertThat(PdfFile.of(service.history(ME, CAR, null)).pictures()).isOne();
    }

    /** Otherwise each document that cannot be made would leave less room for the others. */
    @Test
    void givesItsTurnBackAfterAFailure() {
        UUID unknown = UUID.randomUUID();
        when(reader.job(ME.shopId(), unknown)).thenThrow(new ApiException(ErrorCode.SERVICE_RECORD_NOT_FOUND));

        for (int i = 0; i < 3; i++) {
            assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> service.job(ME, unknown, null))
                    .extracting(ApiException::code)
                    .isEqualTo(ErrorCode.SERVICE_RECORD_NOT_FOUND);
        }
    }
}
