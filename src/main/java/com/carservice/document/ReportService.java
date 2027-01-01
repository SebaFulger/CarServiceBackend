package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.common.Turns;
import com.carservice.common.Turns.Turn;
import com.carservice.storage.FileStorage;
import com.carservice.tenancy.SignedInUser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** Makes reports as PDFs, for each request anew. Nothing here is inside a transaction. */
@Service
class ReportService {

    private final ReportReader reader;
    private final FileStorage files;
    private final DocumentTexts texts;
    private final PdfFonts fonts;
    private final DocumentProperties settings;
    private final Clock clock;
    private final Turns turns;

    ReportService(
            ReportReader reader,
            FileStorage files,
            DocumentTexts texts,
            PdfFonts fonts,
            DocumentProperties settings,
            Clock clock) {
        this.reader = reader;
        this.files = files;
        this.texts = texts;
        this.fonts = fonts;
        this.settings = settings;
        this.clock = clock;
        this.turns = new Turns(settings.pdfsAtOnce(), settings.pdfsPerShop(), settings.turnTimeout());
    }

    /** @param language null for the one of the shop */
    byte[] history(SignedInUser me, UUID vehicleId, @Nullable Language language) {
        return draw(me.shopId(), () -> reader.history(me.shopId(), vehicleId), language);
    }

    /** @param language null for the one of the shop */
    byte[] job(SignedInUser me, UUID serviceRecordId, @Nullable Language language) {
        return draw(me.shopId(), () -> reader.job(me.shopId(), serviceRecordId), language);
    }

    /** Also reads the report only when its turn has come, or those that wait could fill the memory. */
    byte[] draw(UUID shopId, Supplier<Report> source, @Nullable Language language) {
        try (var turn = takeTurn(shopId)) {
            Report report = source.get();
            Wording words = texts.in(language == null ? report.shop().language() : language);
            return ReportPdf.draw(report, words, fonts, logoOf(report), clock.instant());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** For whatever else reads a whole history. All of them share the memory. */
    Turn takeTurn(UUID shopId) {
        return turns.take(shopId);
    }

    private @Nullable BufferedImage logoOf(Report report) {
        return Optional.ofNullable(report.logoKey())
                .flatMap(key -> files.read(key, settings.maxLogoSize(), settings.logoTimeout()))
                .flatMap(LogoPicture::open)
                .orElse(null);
    }
}
