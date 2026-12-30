package com.carservice.common.error;

import com.carservice.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolation;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.util.DisconnectedClientHelper;
import tools.jackson.databind.exc.MismatchedInputException;

/** The one place where a failure inside Spring MVC becomes an answer. The base class covers MVC's own exceptions. */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler
    ResponseEntity<Object> handleRefusal(ApiException refusal, WebRequest request) {
        HttpHeaders headers = new HttpHeaders();
        refusal.retryAfter().ifPresent(seconds -> headers.set(HttpHeaders.RETRY_AFTER, seconds));
        return answer(refusal.code(), refusal.fieldErrors(), headers, request);
    }

    @ExceptionHandler
    ResponseEntity<Object> handleForbidden(AccessDeniedException e, WebRequest request) {
        return answer(ErrorCode.FORBIDDEN, List.of(), HttpHeaders.EMPTY, request);
    }

    @ExceptionHandler
    ResponseEntity<Object> handleStaleVersion(OptimisticLockingFailureException e, WebRequest request) {
        return answer(ErrorCode.STALE_VERSION, List.of(), HttpHeaders.EMPTY, request);
    }

    @ExceptionHandler
    ResponseEntity<Object> handleBrokenConstraint(DataIntegrityViolationException e, WebRequest request) {
        return UniqueRule.brokenBy(e)
                .map(rule -> handleRefusal(rule.refusal(), request))
                .orElseGet(() -> handleUnexpected(e, request));
    }

    /** The firewall and Tomcat look at a parameter only once it is read, which can be as late as here. */
    @ExceptionHandler({RequestRejectedException.class, InvalidParameterException.class})
    ResponseEntity<Object> handleUnreadableParameter(RuntimeException e, WebRequest request) {
        return answer(ErrorCode.MALFORMED_REQUEST, List.of(), HttpHeaders.EMPTY, request);
    }

    /**
     * Once a part of a file is out there is no other answer. {@link UnexpectedErrorFilter} then logs the error and has the
     * connection closed.
     */
    @ExceptionHandler
    ResponseEntity<Object> handleAnythingElse(Exception e, WebRequest request, HttpServletResponse response)
            throws Exception {
        if (response.isCommitted()) {
            throw e;
        }
        response.resetBuffer();
        return handleUnexpected(e, request);
    }

    ResponseEntity<Object> handleUnexpected(Exception e, WebRequest request) {
        log.error("Unexpected error", e);
        return answer(ErrorCode.INTERNAL_ERROR, List.of(), HttpHeaders.EMPTY, request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Stream<ConstraintViolation<?>> violations =
                e.getAllErrors().stream().map(error -> error.unwrap(ConstraintViolation.class));
        return answer(ErrorCode.VALIDATION_FAILED, FieldErrors.in(violations), headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Stream<ConstraintViolation<?>> violations = e.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .<ConstraintViolation<?>>map(error -> result.unwrap(error, ConstraintViolation.class)));
        List<ApiFieldError> asSent = FieldErrors.in(violations).stream()
                .map(error -> new ApiFieldError(nameOnTheWire(error.field(), e), error.code()))
                .toList();
        return answer(ErrorCode.VALIDATION_FAILED, asSent, headers, request);
    }

    /** A header such as If-None-Match cannot have its name in Java. Everything else has. */
    private static String nameOnTheWire(String parameter, HandlerMethodValidationException e) {
        return e.getParameterValidationResults().stream()
                .map(ParameterValidationResult::getMethodParameter)
                .filter(checked -> parameter.equals(checked.getParameterName()))
                .map(checked -> checked.getParameterAnnotation(RequestHeader.class))
                .filter(Objects::nonNull)
                .map(RequestHeader::name)
                .findFirst()
                .orElse(parameter);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return answer(ErrorCode.VALIDATION_FAILED, List.of(FieldErrors.in(e)), headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
            MissingServletRequestParameterException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var leftOut = new ApiFieldError(e.getParameterName(), FieldErrorCode.REQUIRED);
        return answer(ErrorCode.VALIDATION_FAILED, List.of(leftOut), headers, request);
    }

    /** Blank text counts as left out, which an id in the path cannot be. */
    @Override
    protected ResponseEntity<Object> handleMissingPathVariable(
            MissingPathVariableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (!e.isMissingAfterConversion()) {
            return handleUnexpected(e, request);
        }
        var blank = new ApiFieldError(e.getVariableName(), FieldErrorCode.INVALID_FORMAT);
        return answer(ErrorCode.VALIDATION_FAILED, List.of(blank), headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Optional<ApiFieldError> wrongField =
                e.getCause() instanceof MismatchedInputException mismatch ? FieldErrors.in(mismatch) : Optional.empty();
        return wrongField
                .map(field -> answer(ErrorCode.VALIDATION_FAILED, List.of(field), headers, request))
                .orElseGet(() -> answer(ErrorCode.MALFORMED_REQUEST, List.of(), headers, request));
    }

    /** A client that hangs up is not our error. Only asked here, because a lost database connection looks the same. */
    @Override
    protected @Nullable ResponseEntity<Object> handleHttpMessageNotWritable(
            HttpMessageNotWritableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return DisconnectedClientHelper.isClientDisconnectedException(e) ? null : handleUnexpected(e, request);
    }

    /** What the base class handles by status alone: unknown route, wrong method, wrong media type and the like. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            return handleUnexpected(e, request);
        }
        return answer(ErrorCode.forStatus(status.value()), List.of(), headers, request);
    }

    private static ResponseEntity<Object> answer(
            ErrorCode code, List<ApiFieldError> fieldErrors, HttpHeaders headers, WebRequest request) {
        String requestId = RequestIdFilter.idOf(((ServletWebRequest) request).getRequest());
        return ResponseEntity.status(code.status())
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiError.of(code, fieldErrors, requestId));
    }
}
