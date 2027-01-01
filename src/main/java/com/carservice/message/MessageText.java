package com.carservice.message;

/**
 * What customers are told in every language, under the same names in {@code resources/texts}. Never a name of theirs, an
 * amount, a note, or what an appointment is for (ADR 0024).
 */
enum MessageText {
    INSPECTION,
    INSURANCE,
    ROAD_TAX,
    MAINTENANCE_BY_DAY,
    MAINTENANCE_BY_KM,
    MAINTENANCE_BY_DAY_OR_KM,
    MAINTENANCE_DAY_PASSED,
    MAINTENANCE_KM_PASSED,
    APPOINTMENT_CONFIRMED,
    APPOINTMENT_TOMORROW,
    APPOINTMENT_MOVED,
    APPOINTMENT_CANCELLED,
    SENDER,
    PHONE,
    WHY_EMAIL,
    SMS,
    /** Instead of a name of which an SMS can show no letter. */
    SHOP_WITHOUT_LETTERS,
    WORK_WITHOUT_LETTERS,
    /** For the owners, who read every sentence before they switch it on. */
    EXAMPLE_WORK
}
