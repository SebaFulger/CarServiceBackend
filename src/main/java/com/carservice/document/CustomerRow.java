package com.carservice.document;

import com.carservice.customer.ContactChannel;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record CustomerRow(
        UUID id,
        String name,
        @Nullable String phone,
        @Nullable String email,
        @Nullable String address,
        @Nullable ContactChannel preferredChannel,
        @Nullable Instant smsConsentAt,
        @Nullable Instant emailConsentAt,
        @Nullable Instant marketingConsentAt,
        @Nullable String notes,
        Instant createdAt,
        @Nullable Instant archivedAt)
        implements ExportRow {

    static final List<DocumentText> COLUMNS = List.of(
            DocumentText.NAME,
            DocumentText.PHONE,
            DocumentText.EMAIL,
            DocumentText.ADDRESS,
            DocumentText.PREFERRED_CHANNEL,
            DocumentText.SMS_CONSENT_SINCE,
            DocumentText.EMAIL_CONSENT_SINCE,
            DocumentText.MARKETING_CONSENT_SINCE,
            DocumentText.NOTES,
            DocumentText.ADDED_ON,
            DocumentText.ARCHIVED_ON);

    @Override
    public List<@Nullable Object> cells(Wording words, ZoneId zone) {
        return Arrays.asList(
                name,
                phone,
                email,
                address,
                words.of("CHANNEL", preferredChannel),
                ExportRow.day(smsConsentAt, zone),
                ExportRow.day(emailConsentAt, zone),
                ExportRow.day(marketingConsentAt, zone),
                notes,
                ExportRow.day(createdAt, zone),
                ExportRow.day(archivedAt, zone));
    }
}
