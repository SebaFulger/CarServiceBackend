package com.carservice.common.error;

/** One wrong field, spelled as the client sent it. */
public record ApiFieldError(String field, FieldErrorCode code, String message) {

    public ApiFieldError(String field, FieldErrorCode code) {
        this(field, code, code.message());
    }
}
