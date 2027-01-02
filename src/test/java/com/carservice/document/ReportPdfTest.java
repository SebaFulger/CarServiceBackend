package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Language;
import com.carservice.document.Report.Job;
import com.carservice.document.Report.Owner;
import com.carservice.jobtemplate.WorkLineKind;
import com.carservice.servicerecord.WorkLineResponse;
import com.carservice.shop.Currency;
import com.carservice.shop.ShopDetails;
import com.carservice.support.PdfFile;
import com.carservice.vehicle.Fuel;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Reads the text back out of the file, as whoever searches or copies it would. */
class ReportPdfTest {

    private static final PdfFonts FONTS = new PdfFonts();
    private static final DocumentTexts TEXTS = new DocumentTexts();
    private static final Owner OWNER = new Owner("Ștefănescu Ana", "0744 123 456");

    @Test
    void showsTheShopTheCarTheOwnerAndTheWork() throws IOException {
        PdfFile pdf = draw(Reports.history(OWNER, Reports.job("Frâne", Reports.LABOUR, Reports.PART)), Language.RO);

        assertThat(pdf.text())
                .contains(
                        "Atelier Nord Strada Fabricii 12, Cluj-Napoca",
                        "0700 000 100 · atelier@nord.test · https://nord.test CUI RO12345678",
                        "Istoric service Întocmit la 29.12.2026",
                        "Vehicul CJ 12 STF Dacia Logan VIN: UU1KSD0A658000001 An: 2018 Motor: 1.5 dCi 90 CP"
                                + " Combustibil: Motorină Kilometraj: 125.000 km",
                        "Client Ștefănescu Ana Telefon: 0744 123 456",
                        "15.01.2026 125.000 km Frâne Mecanic: Vlad Câmpean",
                        "Descriere Tip Cantitate Preț unitar, lei Valoare, lei",
                        "Înlocuit plăcuțe față Manoperă 1,5 180,00 270,00",
                        "Plăcuțe de frână Piesă 1 1.710,50 1.710,50",
                        "Manoperă 270,00 lei Piese 1.710,50 lei Total 1.980,50 lei",
                        "Garanție: 12 luni la piese Vă mulțumim!",
                        "Pagina 1 din 1");
        assertThat(pdf.metadata())
                .contains("Title=Istoric service CJ 12 STF", "Author=Atelier Nord", "language=ro-RO")
                .doesNotContain("Ștefănescu", "0744", "Vlad");
    }

    @Test
    void speaksEnglish() throws IOException {
        PdfFile pdf = draw(Reports.history(OWNER, Reports.job("Frâne", Reports.LABOUR)), Language.EN);

        assertThat(pdf.text())
                .contains(
                        "Service history Made on 29 Dec 2026",
                        "Fuel: Diesel Mileage: 125,000 km",
                        "15 Jan 2026",
                        "Description Type Quantity Unit price, RON Amount, RON",
                        "Labour 1.5 180.00 270.00 Total 1,980.50 RON",
                        "Page 1 of 1");
        assertThat(pdf.metadata()).contains("language=en");
    }

    /** With f followed by f, i and l, which the font joins into letters that nobody could search for. */
    @ParameterizedTest
    @EnumSource
    void givesEveryLetterBackAsItWasTyped(Language language) throws IOException {
        String text = "ăâîșț ĂÂÎȘȚ şţ, fișă, efficient offline suflantă, Weiß Škoda „½” – 5 €";

        PdfFile pdf = draw(Reports.history(OWNER, Reports.job(text, Reports.PART)), language);

        assertThat(pdf.text()).contains(text);
    }

    @Test
    void showsAQuestionMarkForWhatTheFontDoesNotHave() throws IOException {
        var owner = new Owner("Ana 🚗 محمد Иван s\u0327t\u200bu\tv", null);

        assertThat(draw(Reports.history(owner), Language.RO).text()).contains("Ana ? ???? ???? ştu v");
    }

    @Test
    void repeatsTheHeadOfALongTableOnEveryPage() throws IOException {
        WorkLineResponse[] lines = IntStream.rangeClosed(1, 50)
                .mapToObj(n -> Reports.line(WorkLineKind.PART, "Piesa " + n + " și restul", "1", "2.00", "2.00"))
                .toArray(WorkLineResponse[]::new);

        PdfFile pdf = draw(Reports.history(OWNER, Reports.job("Multe", lines)), Language.RO);

        assertThat(pdf.pages())
                .filteredOn(page -> page.contains("Piesa 1 ") || page.contains("Piesa 50 "))
                .hasSize(2)
                .allSatisfy(page -> assertThat(page).containsOnlyOnce("Descriere Tip Cantitate"));
        assertThat(pdf.pages()).allSatisfy(page -> assertThat(page).contains("CJ 12 STF", "Atelier Nord Pagina "));
        assertThat(pdf.text())
                .contains(IntStream.rangeClosed(1, 50)
                        .mapToObj(n -> "Piesa " + n + " și restul Piesă 1 2,00")
                        .toList())
                .contains("Total 1.980,50 lei");
    }

    /** Everything as long as the API allows, and nothing with a place to break it. */
    @Test
    void cutsNothingOff() throws IOException {
        String endless = "W".repeat(60);
        var shop = new ShopDetails(
                "S".repeat(120),
                "T".repeat(20),
                "1".repeat(30),
                "e".repeat(254),
                "w".repeat(200),
                "a\n".repeat(100),
                "C".repeat(80),
                Currency.EUR,
                Language.RO,
                null,
                "f\n".repeat(250));
        var car = new Report.Car(
                "WWWWWWWWWWWW", "W".repeat(17), endless, endless, 2018, endless, Fuel.PLUG_IN_HYBRID, 9_999_999);
        var job = new Job(
                LocalDate.of(2026, 1, 15),
                9_999_999,
                "M".repeat(120),
                "X".repeat(4000),
                false,
                "G".repeat(200),
                Collections.nCopies(
                        50,
                        Reports.line(
                                WorkLineKind.PART, "D".repeat(200), "999999.999", "9999999999.99", "9999999999.99")),
                new BigDecimal("9999999999.99"));
        var report = new Report(
                DocumentText.JOB_REPORT,
                shop,
                null,
                LocalDate.of(2026, 12, 29),
                car,
                new Owner("O".repeat(120), "2".repeat(30)),
                List.of(job),
                false);

        PdfFile pdf = draw(report, Language.RO);

        String letters = pdf.text().replaceAll("[^A-Za-z0-9]", "");
        assertThat(pdf.fitsOnItsPages()).isTrue();
        assertThat(pdf.pages()).hasSizeLessThan(20);
        assertThat(count(letters, 'X')).isEqualTo(4000);
        assertThat(count(letters, 'O')).isEqualTo(120);
        assertThat(count(letters, 'G')).isEqualTo(201); // and the one of Garanție
        assertThat(count(letters, 'D')).isGreaterThanOrEqualTo(50 * 200);
        assertThat(pdf.text()).contains("Lucrare neterminată", "9.999.999.999,99 EUR");
    }

    @Test
    void saysWhetherWorkIsMissing() throws IOException {
        assertThat(draw(Reports.history(OWNER), Language.RO).text())
                .contains("Nu există încă lucrări terminate.")
                .doesNotContain("Lucrările mai vechi", "Total");
        Report full = Reports.history(OWNER, Reports.job("Frâne", Reports.PART));
        assertThat(draw(full, Language.RO).text()).doesNotContain("Nu există", "neterminată", "Lucrările mai vechi");
        var cut = new Report(full.title(), full.shop(), null, full.madeOn(), full.car(), OWNER, full.jobs(), true);
        assertThat(draw(cut, Language.RO).text()).contains("Lucrările mai vechi nu au încăput");
    }

    /** Four thousand letters can be two thousand lines, and a car can have five hundred jobs. */
    @Test
    void endsAfterSomeHundredPagesWhateverPeopleHaveTyped() throws IOException {
        Job[] jobs = Collections.nCopies(500, Reports.job("ș\n".repeat(2000))).toArray(Job[]::new);

        PdfFile pdf = draw(Reports.history(OWNER, jobs), Language.RO);

        assertThat(pdf.pages()).hasSizeBetween(300, 350);
        assertThat(pdf.pages().getLast()).contains("Lucrările mai vechi nu au încăput");
    }

    @Test
    void showsTheLogoNextToTheShop() throws IOException {
        byte[] file = ReportPdf.draw(
                Reports.history(OWNER),
                TEXTS.in(Language.RO),
                FONTS,
                new BufferedImage(40, 30, BufferedImage.TYPE_INT_ARGB),
                Instant.EPOCH);

        assertThat(PdfFile.of(file).pictures()).isOne();
    }

    private static PdfFile draw(Report report, Language language) throws IOException {
        return PdfFile.of(ReportPdf.draw(report, TEXTS.in(language), FONTS, null, Instant.EPOCH));
    }

    private static long count(String text, char letter) {
        return text.chars().filter(each -> each == letter).count();
    }
}
