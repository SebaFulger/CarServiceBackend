package com.carservice.common.error;

import java.util.List;

/** The body of every error response. */
public record ApiError(int status, ErrorCode code, String message, List<ApiFieldError> fieldErrors, String requestId) {

    static ApiError of(ErrorCode code, List<ApiFieldError> fieldErrors, String requestId) {
        return new ApiError(code.status().value(), code, code.message(), fieldErrors, requestId);
    }

    /** For a status that the servlet container chose, which may have no code of its own. */
    static ApiError ofStatus(int status, String requestId) {
        ErrorCode code = ErrorCode.forStatus(status);
        return new ApiError(status, code, code.message(), List.of(), requestId);
    }
}
