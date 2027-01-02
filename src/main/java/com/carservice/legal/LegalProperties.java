package com.carservice.legal;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/**
 * Who runs this server and who works for it. Nothing here is needed to start: what is missing makes the legal texts a draft.
 *
 * @param operator the name of the company or person that runs the platform
 * @param taxId and registry its numbers
 * @param address and email where people write
 * @param hosting name and country of the company that has the server
 * @param mailProvider the same for emails
 * @param storage the same for files, if there is a storage
 * @param backups the same for copies of the backups, if they go anywhere
 * @param errorReports the same for Sentry, if the API or one of the apps uses it
 * @param approved the version of the newest text, once a lawyer has approved all of them
 */
@ConfigurationProperties("app.legal")
record LegalProperties(
        @Nullable String operator,
        @Nullable String taxId,
        @Nullable String registry,
        @Nullable String address,
        @Nullable String email,
        @Nullable String hosting,
        @Nullable String mailProvider,
        @Nullable String storage,
        @Nullable String backups,
        @Nullable String errorReports,
        @DateTimeFormat(iso = ISO.DATE) @Nullable LocalDate approved) {

    /** As the texts name them in braces. One without a value has null. */
    Map<String, @Nullable String> placeholders() {
        Map<String, @Nullable String> values = new LinkedHashMap<>();
        values.put("operator", operator);
        values.put("taxId", taxId);
        values.put("registry", registry);
        values.put("address", address);
        values.put("email", email);
        values.put("hosting", hosting);
        values.put("mailProvider", mailProvider);
        values.put("storage", storage);
        values.put("backups", backups);
        values.put("errorReports", errorReports);
        return values;
    }
}
