package com.carservice.common.error;

import org.springframework.http.HttpStatus;

/** Every error the API can answer with. Clients translate the code; the message is for developers. */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "At least one field is not valid."),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "The request cannot be read."),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "A valid access token is needed."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "The email or the password is wrong."),
    SESSION_ENDED(HttpStatus.UNAUTHORIZED, "The session has ended, sign in again."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Your role does not allow this."),
    CSRF_FAILED(HttpStatus.FORBIDDEN, "The X-XSRF-TOKEN header has to match the XSRF-TOKEN cookie."),
    ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "The account is disabled."),
    SHOP_SUSPENDED(HttpStatus.FORBIDDEN, "The shop is suspended."),
    SHOP_CLOSED(HttpStatus.FORBIDDEN, "The shop is closed."),
    REGISTRATION_CLOSED(HttpStatus.FORBIDDEN, "New shops cannot be made now."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such endpoint."),
    CUSTOMER_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such customer."),
    VEHICLE_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such vehicle."),
    SERVICE_RECORD_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such service record."),
    JOB_TEMPLATE_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such job template."),
    MAINTENANCE_NOT_FOUND(HttpStatus.NOT_FOUND, "The vehicle is not reminded of this work."),
    APPOINTMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such appointment."),
    TIME_OFF_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such time off."),
    ATTACHMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such file."),
    SHARE_LINK_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such share link."),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such user."),
    INVITATION_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such invitation."),
    SHOP_NOT_FOUND(HttpStatus.NOT_FOUND, "There is no such shop."),
    LINK_NOT_VALID(HttpStatus.NOT_FOUND, "The link does not work, or not any more."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "The endpoint does not support this method."),
    NOT_ACCEPTABLE(
            HttpStatus.NOT_ACCEPTABLE, "The endpoint does not answer in any of the types that the request accepts."),
    EMAIL_TAKEN(HttpStatus.CONFLICT, "The email already has an account."),
    LICENSE_PLATE_TAKEN(HttpStatus.CONFLICT, "Another vehicle has this license plate."),
    VIN_TAKEN(HttpStatus.CONFLICT, "Another vehicle has this VIN."),
    TEMPLATE_NAME_TAKEN(HttpStatus.CONFLICT, "Another job template has this name."),
    MECHANIC_BUSY(HttpStatus.CONFLICT, "The colleague has something else at that time."),
    STALE_VERSION(HttpStatus.CONFLICT, "Someone else saved first, load the latest version."),
    LAST_OWNER(HttpStatus.CONFLICT, "The shop needs at least one active owner."),
    MILEAGE_CONFLICT(HttpStatus.CONFLICT, "The mileage does not fit what is already known."),
    CURRENCY_LOCKED(HttpStatus.CONFLICT, "The shop has amounts in its currency, so it stays."),
    STORAGE_FULL(HttpStatus.CONFLICT, "The shop has no room for more files."),
    FILE_NOT_ACCEPTED(HttpStatus.BAD_REQUEST, "The file is not one that the endpoint takes."),
    EXPORT_TOO_LARGE(HttpStatus.BAD_REQUEST, "The file would have too many rows, ask for a shorter time."),
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "The request body is too large."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The endpoint does not take a body of this type."),
    CLIENT_TOO_OLD(HttpStatus.UPGRADE_REQUIRED, "This version of the app is too old, or cannot be read."),
    TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "Too many wrong passwords, try again later."),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests, try again later."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on the server."),
    UPLOADS_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Files cannot be stored or shown now, try again later.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }

    /** For refusals that come from Spring MVC or the servlet container and only have a status. */
    static ErrorCode forStatus(int status) {
        return switch (status) {
            case 401 -> UNAUTHENTICATED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 406 -> NOT_ACCEPTABLE;
            case 413 -> PAYLOAD_TOO_LARGE;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            // From Tomcat, for a transfer encoding or an HTTP version it does not know.
            case 501, 505 -> MALFORMED_REQUEST;
            default -> status >= 400 && status < 500 ? MALFORMED_REQUEST : INTERNAL_ERROR;
        };
    }
}
