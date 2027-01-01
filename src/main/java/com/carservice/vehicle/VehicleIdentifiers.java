package com.carservice.vehicle;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The one spelling of plates and VINs. Checked, stored and compared in this form, however people type them. */
public final class VehicleIdentifiers {

    private static final Pattern NOT_A_LETTER_OR_DIGIT = Pattern.compile("[^\\p{L}\\p{Nd}]");
    private static final Pattern SPACE_OR_HYPHEN = Pattern.compile("[\\s\\p{Z}-]");

    private static final Pattern LICENSE_PLATE = Pattern.compile(".{2,12}");

    /** I, O and Q are never used, because they look like 1 and 0. */
    private static final Pattern VIN = Pattern.compile("[A-HJ-NPR-Z0-9]{17}");

    /** Begins with the county. The web app has the same list. */
    private static final Pattern ROMANIAN_PLATE =
            Pattern.compile("(AB|AG|AR|B|BC|BH|BN|BR|BT|BV|BZ|CJ|CL|CS|CT|CV|DB|DJ|GJ|GL|GR|HD|HR|IF|IL|IS|MH|MM|MS|NT"
                    + "|OT|PH|SB|SJ|SM|SV|TL|TM|TR|VL|VN|VS)(\\d{2,3})([A-Z]{3})");

    private VehicleIdentifiers() {}

    /** With the spaces that a Romanian plate has on the car. Any other is shown as it is stored. */
    public static String plateForPeople(String stored) {
        Matcher romanian = ROMANIAN_PLATE.matcher(stored);
        return romanian.matches() ? romanian.group(1) + " " + romanian.group(2) + " " + romanian.group(3) : stored;
    }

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
