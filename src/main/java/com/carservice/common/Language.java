package com.carservice.common;

import java.util.Locale;

/** The languages of emails and documents. The web app chooses its own. */
public enum Language {
    RO(Locale.of("ro", "RO")),
    EN(Locale.ENGLISH);

    private final Locale locale;

    Language(Locale locale) {
        this.locale = locale;
    }

    /** For names of months, and for how numbers are written. */
    public Locale locale() {
        return locale;
    }
}
