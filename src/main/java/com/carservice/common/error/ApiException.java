package com.carservice.common.error;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** A refusal with a code from the contract. Services throw it, {@link ApiExceptionHandler} answers with it. */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final List<ApiFieldError> fieldErrors;
    private final Duration retryAfter;

    public ApiException(ErrorCode code) {
        this(code, List.of(), null);
    }

    private ApiException(ErrorCode code, List<ApiFieldError> fieldErrors, Duration retryAfter) {
        super(code.name());
        this.code = code;
        this.fieldErrors = fieldErrors;
        this.retryAfter = retryAfter;
    }

    public static ApiException invalidField(String field, FieldErrorCode problem) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiFieldError(field, problem)), null);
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

    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }
}
