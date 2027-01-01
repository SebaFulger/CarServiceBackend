package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.common.stream.Destination;
import com.carservice.common.stream.UntilDeadline;
import com.carservice.storage.FileStorage;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.TenantScope;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import tools.jackson.core.exc.JacksonIOException;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a share link shows. There is no session, so the shop comes from the token.
 *
 * <p>The link is looked up before anyone waits. A stranger with a link that does not work gets their answer at once, and
 * cannot take a turn from the shop whose id they have written into a token.
 */
@Service
class SharedReportService {

    private final ReportReader reader;
    private final ReportService reports;
    private final FileStorage files;
    private final JsonMapper json;
    private final DocumentProperties settings;
    private final Clock clock;

    SharedReportService(
            ReportReader reader,
            ReportService reports,
            FileStorage files,
            JsonMapper json,
            DocumentProperties settings,
            Clock clock) {
        this.reader = reader;
        this.reports = reports;
        this.files = files;
        this.json = json;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * A whole history can be as long as in a PDF. It is read and written in a turn, so that only a few are in memory. One
     * job is small and waits for nobody.
     */
    void open(String linkToken, Destination destination) throws IOException {
        ShopToken token = ShopToken.ofLink(linkToken);
        try (var turn = isWholeHistory(token) ? reports.takeTurn(token.shopId()) : null) {
            ReportForStrangers shown = TenantScope.inShop(token.shopId(), () -> reader.shared(token));
            String logoUrl = Optional.ofNullable(shown.report().logoKey())
                    .flatMap(files::addressOf)
                    .orElse(null);
            // Nobody keeps a turn for longer than the others would wait for it.
            Instant deadline = clock.instant().plus(settings.turnTimeout());
            json.writeValue(new UntilDeadline(destination.open(), clock, deadline), SharedReport.from(shown, logoUrl));
        } catch (JacksonIOException e) {
            throw e.getCause();
        }
    }

    /** @param language null for the one of the shop */
    byte[] download(String linkToken, @Nullable Language language) {
        ShopToken token = ShopToken.ofLink(linkToken);
        return TenantScope.inShop(token.shopId(), () -> {
            reader.workingLink(token);
            return reports.draw(token.shopId(), () -> reader.shared(token).report(), language);
        });
    }

    private boolean isWholeHistory(ShopToken token) {
        return TenantScope.inShop(token.shopId(), () -> reader.workingLink(token))
                        .serviceRecordId()
                == null;
    }
}
