package com.carservice.document;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.util.StringUtils;

/** What documents say in every language, under the same names in {@code resources/texts}. */
enum DocumentText {
    HISTORY,
    JOB_REPORT,
    CREATED_ON,
    PAGE_OF,
    VEHICLE,
    CUSTOMER,
    YEAR,
    ENGINE,
    FUEL,
    MILEAGE,
    MECHANIC,
    TAX_ID,
    PHONE,
    UNFINISHED,
    NO_WORK,
    OLDER_LEFT_OUT,
    KIND,
    DESCRIPTION,
    QUANTITY,
    UNIT_PRICE,
    AMOUNT,
    LABOUR,
    PART,
    PARTS,
    TOTAL,
    WARRANTY,
    CURRENCY_RON,
    CURRENCY_EUR,
    FUEL_PETROL,
    FUEL_DIESEL,
    FUEL_LPG,
    FUEL_CNG,
    FUEL_HYBRID,
    FUEL_PLUG_IN_HYBRID,
    FUEL_ELECTRIC,
    FUEL_OTHER,
    LICENSE_PLATE,
    VIN,
    BRAND,
    MODEL,
    COLOUR,
    INSPECTION_EXPIRES_ON,
    INSURANCE_EXPIRES_ON,
    ROAD_TAX_EXPIRES_ON,
    NAME,
    EMAIL,
    ADDRESS,
    PREFERRED_CHANNEL,
    SMS_CONSENT_SINCE,
    EMAIL_CONSENT_SINCE,
    MARKETING_CONSENT_SINCE,
    NOTES,
    ADDED_ON,
    ARCHIVED_ON,
    SERVICE_DATE,
    STATUS,
    CURRENCY,
    CHANNEL_PHONE,
    CHANNEL_SMS,
    CHANNEL_EMAIL,
    STATUS_DRAFT,
    STATUS_IN_PROGRESS,
    STATUS_DONE,
    STATUS_INVOICED;

    private final String key = StringUtils.uncapitalize(Arrays.stream(name().split("_"))
            .map(word -> StringUtils.capitalize(word.toLowerCase(Locale.ROOT)))
            .collect(Collectors.joining()));

    /** As the files spell it, such as {@code pageOf}. */
    String key() {
        return key;
    }
}
