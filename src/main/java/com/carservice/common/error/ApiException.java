package com.carservice.common.error;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** A refusal with a code from the contract. Services throw it, {@link ApiExceptionHandler} answers with it. */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final List<ApiFieldError> fieldErrors;
    private final Duration wait;

    public ApiException(ErrorCode code) {
        this(code, List.of(), null);
    }

    private ApiException(ErrorCode code, List<ApiFieldError> fieldErrors, Duration wait) {
        super(code.name());
        this.code = code;
        this.fieldErrors = fieldErrors;
        this.wait = wait;
    }

    public static ApiException invalidField(String field, FieldErrorCode problem) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiFieldError(field, problem)), null);
    }

    /** For a value that nobody else may have. */
    public static ApiException taken(ErrorCode code, String field) {
        return new ApiException(code, List.of(new ApiFieldError(field, FieldErrorCode.TAKEN)), null);
    }

    /** A mileage never goes down, unless an owner says why. */
    public static ApiException mileageConflict() {
        var wrong = new ApiFieldError("mileageKm", FieldErrorCode.OUT_OF_ORDER);
        return new ApiException(ErrorCode.MILEAGE_CONFLICT, List.of(wrong), null);
    }

    public static ApiException tryAgainAfter(ErrorCode code, Duration wait) {
        return new ApiException(code, List.of(), wait);
    }

    public ErrorCode code() {
        return code;
    }

    public List<ApiFieldError> fieldErrors() {
        return fieldErrors;
    }

    /** The Retry-After header in seconds, rounded up so that the wait is really over by then. */
    public Optional<String> retryAfter() {
        return Optional.ofNullable(wait)
                .map(time -> String.valueOf(Math.max(1, time.plusMillis(999).toSeconds())));
    }
}
