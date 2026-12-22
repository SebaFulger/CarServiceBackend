package com.carservice.common.error;

import java.util.List;

/** The body of every error response. */
public record ApiError(int status, ErrorCode code, String message, List<ApiFieldError> fieldErrors, String requestId) {

    static ApiError of(ErrorCode code, List<ApiFieldError> fieldErrors, String requestId) {
        return new ApiError(code.status().value(), code, code.message(), fieldErrors, requestId);
    }

    /** For a refusal by the servlet container, which only has a status. The answer takes the status of its code. */
    static ApiError ofStatus(int status, String requestId) {
        return of(ErrorCode.forStatus(status), List.of(), requestId);
    }
}
