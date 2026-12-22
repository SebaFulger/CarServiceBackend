package com.carservice.vehicle;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** The one spelling of plates and VINs. Checked, stored and compared in this form, however people type them. */
final class VehicleIdentifiers {

    private static final Pattern NOT_A_LETTER_OR_DIGIT = Pattern.compile("[^\\p{L}\\p{Nd}]");
    private static final Pattern SPACE_OR_HYPHEN = Pattern.compile("[\\s\\p{Z}-]");

    private static final Pattern LICENSE_PLATE = Pattern.compile(".{2,12}");

    /** I, O and Q are never used, because they look like 1 and 0. */
    private static final Pattern VIN = Pattern.compile("[A-HJ-NPR-Z0-9]{17}");

    private VehicleIdentifiers() {}

    /** Letters outside A to Z stay: on a German plate MÜ and MU are different towns. */
    static String normalisePlate(String typed) {
        String composed = Normalizer.normalize(typed, Normalizer.Form.NFC);
        return NOT_A_LETTER_OR_DIGIT.matcher(composed.toUpperCase(Locale.ROOT)).replaceAll("");
    }

    static String normaliseVin(String typed) {
        return SPACE_OR_HYPHEN.matcher(typed.toUpperCase(Locale.ROOT)).replaceAll("");
    }

    static boolean isPlate(String typed) {
        return LICENSE_PLATE.matcher(normalisePlate(typed)).matches();
    }

    static boolean isVin(String typed) {
        return VIN.matcher(normaliseVin(typed)).matches();
    }
}
