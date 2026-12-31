package com.carservice.audit;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.util.StringUtils;

/**
 * Every field that an entry can name (ADR 0010). Complete, because clients have a word for each. An entry itself keeps
 * the name as text, so that this release can read what a newer one has written.
 */
enum AuditField {
    ACTIVE(Values.KEPT),
    ADDRESS(Values.LEFT_OUT),
    APPOINTMENT_ID(Values.KEPT),
    BRAND(Values.LEFT_OUT),
    CITY(Values.LEFT_OUT),
    COLOUR(Values.LEFT_OUT),
    CONTACT_NAME(Values.LEFT_OUT),
    CONTACT_PHONE(Values.LEFT_OUT),
    CONTENT_TYPE(Values.KEPT),
    CURRENCY(Values.KEPT),
    CUSTOMER_ID(Values.KEPT),
    DAY(Values.KEPT),
    DESCRIPTION(Values.LEFT_OUT),
    DONE_KM(Values.KEPT),
    DONE_ON(Values.KEPT),
    EMAIL(Values.LEFT_OUT),
    EMAIL_CONSENT(Values.KEPT),
    END_TIME(Values.KEPT),
    ENGINE(Values.LEFT_OUT),
    EXPIRES_AT(Values.KEPT),
    FILE_NAME(Values.LEFT_OUT),
    FROM_DAY(Values.KEPT),
    FUEL(Values.LEFT_OUT),
    FULL_NAME(Values.LEFT_OUT),
    INSPECTION_EXPIRES_ON(Values.KEPT),
    INSURANCE_EXPIRES_ON(Values.KEPT),
    INTERVAL_KM(Values.KEPT),
    INTERVAL_MONTHS(Values.KEPT),
    JOB_TEMPLATE_ID(Values.KEPT),
    JOB_TEMPLATE_IDS(Values.KEPT),
    KIND(Values.KEPT),
    LABOUR_RATE(Values.KEPT),
    LANGUAGE(Values.KEPT),
    LICENSE_PLATE(Values.LEFT_OUT),
    LINES(Values.KEPT),
    LOGO(Values.LEFT_OUT),
    MARKETING_CONSENT(Values.KEPT),
    MECHANIC_ID(Values.KEPT),
    MILEAGE_KM(Values.KEPT),
    MODEL(Values.LEFT_OUT),
    NAME(Values.LEFT_OUT),
    NOTES(Values.LEFT_OUT),
    NOTICES(Values.KEPT),
    OPENING_HOURS(Values.LEFT_OUT),
    PHONE(Values.LEFT_OUT),
    PREFERRED_CHANNEL(Values.LEFT_OUT),
    REPORT_FOOTER(Values.LEFT_OUT),
    ROAD_TAX_EXPIRES_ON(Values.KEPT),
    ROLE(Values.KEPT),
    SERVICE_DATE(Values.KEPT),
    SERVICE_RECORD_ID(Values.KEPT),
    SIZE_BYTES(Values.KEPT),
    SMS_CONSENT(Values.KEPT),
    START_TIME(Values.KEPT),
    STATUS(Values.KEPT),
    TAX_ID(Values.LEFT_OUT),
    TO_DAY(Values.KEPT),
    TOTAL(Values.KEPT),
    VEHICLE_ID(Values.KEPT),
    VIN(Values.LEFT_OUT),
    WARRANTY_NOTE(Values.LEFT_OUT),
    WEBSITE(Values.LEFT_OUT),
    YEAR(Values.LEFT_OUT);

    /** Kept only where they can never say anything about a person, so that an erasure has nothing to remove. */
    private enum Values {
        KEPT,
        LEFT_OUT
    }

    private final Values values;

    AuditField(Values values) {
        this.values = values;
    }

    static Optional<AuditField> named(String name) {
        return Arrays.stream(values())
                .filter(field -> field.toString().equals(name))
                .findFirst();
    }

    boolean keepsValues() {
        return values == Values.KEPT;
    }

    /** As the API spells it, such as {@code mileageKm}. */
    @Override
    public String toString() {
        return StringUtils.uncapitalize(Arrays.stream(name().split("_"))
                .map(word -> word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT))
                .collect(Collectors.joining()));
    }
}
