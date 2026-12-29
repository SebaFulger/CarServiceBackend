package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.storage.FileStorage;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.TenantScope;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** What a share link shows. There is no session, so the shop comes from the token. */
@Service
class SharedReportService {

    private final ReportReader reader;
    private final ReportService reports;
    private final FileStorage files;

    SharedReportService(ReportReader reader, ReportService reports, FileStorage files) {
        this.reader = reader;
        this.reports = reports;
        this.files = files;
    }

    SharedReport open(String linkToken) {
        ShopToken token = ShopToken.ofLink(linkToken);
        ReportForStrangers shown = TenantScope.inShop(token.shopId(), () -> reader.shared(token));
        String logoUrl = Optional.ofNullable(shown.report().logoKey())
                .flatMap(files::addressOf)
                .orElse(null);
        return SharedReport.from(shown, logoUrl);
    }

    /** @param language null for the one of the shop */
    byte[] download(String linkToken, @Nullable Language language) {
        ShopToken token = ShopToken.ofLink(linkToken);
        return TenantScope.inShop(
                token.shopId(),
                () -> reports.draw(token.shopId(), () -> reader.shared(token).report(), language));
    }
}
