package com.carservice.document;

import com.carservice.document.PdfPaper.Column;
import com.carservice.document.PdfPaper.Side;
import com.carservice.document.PdfPaper.Style;
import com.carservice.document.Report.Car;
import com.carservice.document.Report.Job;
import com.carservice.document.Report.Owner;
import com.carservice.jobtemplate.WorkLineKind;
import com.carservice.servicerecord.WorkLineResponse;
import com.carservice.shop.ShopDetails;
import com.carservice.vehicle.VehicleIdentifiers;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.interactive.viewerpreferences.PDViewerPreferences;
import org.jspecify.annotations.Nullable;

/** Draws one report. What it looks like is all in here, and how text gets onto pages is in {@link PdfPaper}. */
final class ReportPdf {

    /** Far more than any car needs. Without an end, a shop could keep the API busy with descriptions of empty lines. */
    private static final int MOST_PAGES = 300;

    private static final Color INK = new Color(0x182022);
    private static final Color MUTED = new Color(0x55636a);
    private static final Color ACCENT = new Color(0x0e5a68);
    private static final Color WARNING = new Color(0x7d5200);
    private static final Color SOFT = new Color(0xeef2f2);
    private static final Color LINE = new Color(0xd3d9da);
    private static final Color PLATE_BAND = new Color(0x12449b);

    private static final float COLUMN_GAP = 24;
    private static final float HALF = (PdfPaper.WIDTH - COLUMN_GAP) / 2;
    private static final float RIGHT_HALF = PdfPaper.LEFT + HALF + COLUMN_GAP;
    /** With the longest names, so that car and owner always begin on the same page. */
    private static final float MOST_OF_A_CAR = 320;

    private static final float LOGO_WIDTH = 150;
    private static final float LOGO_HEIGHT = 60;

    /** The numbers have room for the largest that the API takes. */
    private static final List<Column> LINE_COLUMNS = List.of(
            new Column(PdfPaper.WIDTH - 314, Side.LEFT),
            new Column(8, Side.LEFT),
            new Column(56, Side.LEFT),
            new Column(60, Side.RIGHT),
            new Column(94, Side.RIGHT),
            new Column(90, Side.RIGHT));

    private static final List<Column> TOTAL_COLUMNS =
            List.of(new Column(PdfPaper.WIDTH - 144, Side.RIGHT), new Column(138, Side.RIGHT));
    private static final List<Column> JOB_COLUMNS = List.of(
            new Column(8, Side.LEFT), new Column(HALF, Side.LEFT), new Column(PdfPaper.WIDTH - HALF - 16, Side.RIGHT));

    private final PDDocument document;
    private final PdfPaper paper;
    private final Report report;
    private final Wording words;
    private final Style title;
    private final Style heading;
    private final Style shopName;
    private final Style sum;
    private final Style warning;
    private final Style text;
    private final Style label;
    private final Style note;
    private final Style plate;

    private ReportPdf(PDDocument document, PdfFonts fonts, Report report, Wording words) throws IOException {
        this.document = document;
        this.report = report;
        this.words = words;
        PdfFont regular = fonts.regular(document);
        PdfFont semiBold = fonts.semiBold(document);
        this.title = new Style(semiBold, 20, ACCENT);
        this.heading = new Style(semiBold, 12, INK);
        this.shopName = new Style(semiBold, 14, INK);
        this.sum = new Style(semiBold, 11, INK);
        this.warning = new Style(semiBold, 9.5f, WARNING);
        this.text = new Style(regular, 9.5f, INK);
        this.label = new Style(semiBold, 8, MUTED);
        this.note = new Style(regular, 8.5f, MUTED);
        this.plate = new Style(semiBold, 15, INK);
        this.paper = new PdfPaper(document);
    }

    static byte[] draw(Report report, Wording words, PdfFonts fonts, @Nullable BufferedImage logo, Instant now)
            throws IOException {
        try (var document = new PDDocument()) {
            var pdf = new ReportPdf(document, fonts, report, words);
            pdf.describe(now);
            return pdf.draw(logo);
        }
    }

    /** For the title bar and for people who have the document read to them. Names the shop and the car, and nobody. */
    private void describe(Instant now) {
        var about = new PDDocumentInformation();
        about.setTitle(words.of(report.title()) + " " + licensePlate());
        about.setAuthor(report.shop().name());
        about.setCreator("CarService");
        about.setCreationDate(GregorianCalendar.from(now.atZone(ZoneOffset.UTC)));
        document.setDocumentInformation(about);
        document.getDocumentCatalog().setLanguage(words.locale().toLanguageTag());
        var reader = new PDViewerPreferences(document.getDocumentCatalog().getCOSObject());
        reader.setDisplayDocTitle(true);
        document.getDocumentCatalog().setViewerPreferences(reader);
    }

    private byte[] draw(@Nullable BufferedImage logo) throws IOException {
        paper.onEachPage(this::drawHeadOfFurtherPages);
        drawShop(logo);
        drawTitle();
        drawCarAndOwner();
        boolean allDrawn = drawJobs();
        if (report.jobs().isEmpty()) {
            paper.write(words.of(DocumentText.NO_WORK), text, PdfPaper.LEFT, PdfPaper.WIDTH);
        }
        if (report.olderLeftOut() || !allDrawn) {
            paper.space(12);
            paper.write(words.of(DocumentText.OLDER_LEFT_OUT), note, PdfPaper.LEFT, PdfPaper.WIDTH);
        }
        drawTextOfTheShop();
        return paper.finish(note, report.shop().name(), number -> words.page(number, paper.pages()));
    }

    private void drawShop(@Nullable BufferedImage logo) throws IOException {
        ShopDetails shop = report.shop();
        float top = paper.y();
        float textX = PdfPaper.LEFT;
        float logoBottom = top;
        if (logo != null) {
            float scale = Math.min(LOGO_WIDTH / logo.getWidth(), LOGO_HEIGHT / logo.getHeight());
            float width = logo.getWidth() * scale;
            float height = logo.getHeight() * scale;
            paper.picture(logo, PdfPaper.LEFT, width, height);
            textX += width + 18;
            logoBottom = top + height;
        }
        float textWidth = PdfPaper.LEFT + PdfPaper.WIDTH - textX;
        paper.write(shop.name(), shopName, textX, textWidth);
        for (String line : List.of(
                joined(", ", shop.address(), shop.city()),
                joined("  ·  ", shop.phone(), shop.email(), shop.website()),
                joined(" ", shop.taxId() == null ? null : words.of(DocumentText.TAX_ID), shop.taxId()))) {
            if (!line.isEmpty()) {
                paper.write(line, note, textX, textWidth);
            }
        }
        paper.moveTo(Math.max(paper.y(), logoBottom) + 12);
        paper.rule(ACCENT, 1.5f);
        paper.space(16);
    }

    private void drawTitle() throws IOException {
        paper.write(words.of(report.title()), title, PdfPaper.LEFT, PdfPaper.WIDTH);
        paper.write(
                words.of(DocumentText.CREATED_ON) + " " + words.day(report.madeOn()),
                note,
                PdfPaper.LEFT,
                PdfPaper.WIDTH);
        paper.space(14);
    }

    private void drawCarAndOwner() throws IOException {
        paper.keepTogether(MOST_OF_A_CAR);
        float top = paper.y();
        drawCar(report.owner() == null ? PdfPaper.WIDTH : HALF);
        if (report.owner() != null) {
            float bottomOfCar = paper.y();
            paper.moveTo(top);
            drawOwner(report.owner());
            paper.moveTo(Math.max(paper.y(), bottomOfCar));
        }
        paper.space(18);
    }

    private void drawCar(float width) throws IOException {
        Car car = report.car();
        paper.write(words.of(DocumentText.VEHICLE), label, PdfPaper.LEFT, width);
        paper.space(4);
        drawPlate();
        paper.write(car.brand() + " " + car.model(), heading, PdfPaper.LEFT, width);
        paper.space(2);
        fact("VIN", car.vin(), PdfPaper.LEFT, width);
        fact(DocumentText.YEAR, car.year(), PdfPaper.LEFT, width);
        fact(DocumentText.ENGINE, car.engine(), PdfPaper.LEFT, width);
        if (car.fuel() != null) {
            fact(DocumentText.FUEL, words.of(DocumentText.of("FUEL", car.fuel())), PdfPaper.LEFT, width);
        }
        if (car.mileageKm() != null) {
            fact(DocumentText.MILEAGE, words.kilometres(car.mileageKm()), PdfPaper.LEFT, width);
        }
    }

    private void drawOwner(Owner owner) throws IOException {
        paper.write(words.of(DocumentText.CUSTOMER), label, RIGHT_HALF, HALF);
        paper.space(4);
        paper.write(owner.name(), heading, RIGHT_HALF, HALF);
        paper.space(2);
        fact(DocumentText.PHONE, owner.phone(), RIGHT_HALF, HALF);
    }

    private void drawPlate() throws IOException {
        String licensePlate = licensePlate();
        float band = 9;
        float height = plate.lineHeight() + 5;
        float width = band + 16 + plate.widthOf(plate.font().clean(licensePlate));
        paper.fill(PLATE_BAND, PdfPaper.LEFT, band, height);
        paper.frame(INK, PdfPaper.LEFT, width, height);
        float top = paper.y();
        paper.space(5);
        paper.write(licensePlate, plate, PdfPaper.LEFT + band + 8, width);
        paper.moveTo(top + height + 7);
    }

    /** @return false if there were too many */
    private boolean drawJobs() throws IOException {
        for (Job job : report.jobs()) {
            if (paper.pages() > MOST_PAGES) {
                return false;
            }
            drawJob(job);
        }
        return true;
    }

    private void drawJob(Job job) throws IOException {
        // With the first lines of what follows, so that no heading stands alone at the end of a page.
        paper.keepTogether(90);
        float bar = heading.lineHeight() + 8;
        paper.fill(SOFT, PdfPaper.LEFT, PdfPaper.WIDTH, bar);
        float top = paper.y();
        paper.space(5);
        paper.row(
                JOB_COLUMNS, List.of("", words.day(job.serviceDate()), words.kilometres(job.mileageKm())), heading, 0);
        paper.moveTo(top + bar + 7);
        if (!job.finished()) {
            paper.write(words.of(DocumentText.UNFINISHED), warning, PdfPaper.LEFT, PdfPaper.WIDTH);
            paper.space(4);
        }
        paper.writeParagraphs(job.description(), text);
        paper.space(3);
        fact(DocumentText.MECHANIC, job.mechanic(), PdfPaper.LEFT, PdfPaper.WIDTH);
        if (!job.lines().isEmpty()) {
            drawLines(job.lines());
        }
        drawTotals(job);
        fact(DocumentText.WARRANTY, job.warrantyNote(), PdfPaper.LEFT, PdfPaper.WIDTH);
        paper.space(18);
    }

    private void drawLines(List<WorkLineResponse> lines) throws IOException {
        paper.space(6);
        paper.keepTogether(50);
        drawHeadOfLines();
        paper.onEachPage(() -> {
            drawHeadOfFurtherPages();
            drawHeadOfLines();
        });
        for (WorkLineResponse line : lines) {
            paper.row(
                    LINE_COLUMNS,
                    List.of(
                            line.description(),
                            "",
                            words.of(line.kind() == WorkLineKind.LABOR ? DocumentText.LABOUR : DocumentText.PART),
                            words.quantity(line.quantity()),
                            words.amount(line.unitPrice()),
                            words.amount(line.lineTotal())),
                    text,
                    3);
            paper.rule(LINE, 0.5f);
        }
        paper.onEachPage(this::drawHeadOfFurtherPages);
    }

    private void drawHeadOfLines() throws IOException {
        String inCurrency = ", " + currency();
        paper.row(
                LINE_COLUMNS,
                List.of(
                        words.of(DocumentText.DESCRIPTION),
                        "",
                        words.of(DocumentText.KIND),
                        words.of(DocumentText.QUANTITY),
                        words.of(DocumentText.UNIT_PRICE) + inCurrency,
                        words.of(DocumentText.AMOUNT) + inCurrency),
                label,
                3);
        paper.rule(MUTED, 0.8f);
    }

    private void drawTotals(Job job) throws IOException {
        BigDecimal labour = sum(job.lines(), WorkLineKind.LABOR);
        BigDecimal parts = sum(job.lines(), WorkLineKind.PART);
        paper.space(5);
        paper.keepTogether(54);
        if (labour.signum() > 0 && parts.signum() > 0) {
            total(DocumentText.LABOUR, labour, text);
            total(DocumentText.PARTS, parts, text);
        }
        total(DocumentText.TOTAL, job.total(), sum);
        paper.space(3);
    }

    private void total(DocumentText name, BigDecimal amount, Style style) throws IOException {
        paper.row(TOTAL_COLUMNS, List.of(words.of(name), words.amount(amount) + " " + currency()), style, 1.5f);
    }

    private static BigDecimal sum(List<WorkLineResponse> lines, WorkLineKind kind) {
        return lines.stream()
                .filter(line -> line.kind() == kind)
                .map(WorkLineResponse::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void drawTextOfTheShop() throws IOException {
        if (report.shop().reportFooter() != null) {
            paper.space(6);
            paper.keepTogether(30);
            paper.rule(LINE, 0.8f);
            paper.space(10);
            paper.writeParagraphs(report.shop().reportFooter(), note);
        }
    }

    private void drawHeadOfFurtherPages() throws IOException {
        String what = words.of(report.title()) + "  ·  " + licensePlate();
        paper.write(what, note, PdfPaper.LEFT, PdfPaper.WIDTH);
        paper.space(4);
        paper.rule(LINE, 0.8f);
        paper.space(12);
    }

    private void fact(DocumentText name, @Nullable Object value, float x, float width) throws IOException {
        fact(words.of(name), value, x, width);
    }

    private void fact(String name, @Nullable Object value, float x, float width) throws IOException {
        if (value != null) {
            paper.write(name + ": " + value, text, x, width);
        }
    }

    private String licensePlate() {
        return VehicleIdentifiers.plateForPeople(report.car().licensePlate());
    }

    private String currency() {
        return words.of(DocumentText.of("CURRENCY", report.shop().currency()));
    }

    private static String joined(String separator, @Nullable String... parts) {
        return Stream.of(parts).filter(Objects::nonNull).collect(Collectors.joining(separator));
    }
}
