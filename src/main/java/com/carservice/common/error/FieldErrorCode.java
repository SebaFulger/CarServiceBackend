package com.carservice.common.error;

/** What is wrong with one field. The order matters: if several apply, the first one is sent. */
public enum FieldErrorCode {
    REQUIRED("is required"),
    TOO_SHORT("is too short"),
    TOO_LONG("is too long"),
    INVALID_FORMAT("has the wrong format"),
    INVALID_VALUE("is not one of the allowed values"),
    OUT_OF_RANGE("is outside the allowed range"),
    TOO_MANY_DECIMALS("has more than two decimals"),
    IN_FUTURE("is in the future"),
    OUT_OF_ORDER("does not fit the values before and after it"),
    TAKEN("is already in use"),
    BREACHED_PASSWORD("appears in a known password leak"),
    INCORRECT_PASSWORD("is not the current password");

    private final String message;

    FieldErrorCode(String message) {
        this.message = message;
    }

    String message() {
        return message;
    }
}
