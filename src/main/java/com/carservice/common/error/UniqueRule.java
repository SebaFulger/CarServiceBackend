package com.carservice.common.error;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/** The unique rules that live in the database, and how the API reports each of them. */
enum UniqueRule {
    EMAIL("uq_users_email", ErrorCode.EMAIL_TAKEN, "email"),
    LICENSE_PLATE("uq_vehicles_license_plate", ErrorCode.LICENSE_PLATE_TAKEN, "licensePlate"),
    VIN("uq_vehicles_vin", ErrorCode.VIN_TAKEN, "vin");

    private final String constraint;
    private final ErrorCode code;
    private final String field;

    UniqueRule(String constraint, ErrorCode code, String field) {
        this.constraint = constraint;
        this.code = code;
        this.field = field;
    }

    /** Empty for any other constraint: that is a bug on our side, not something the client can fix. */
    static Optional<UniqueRule> brokenBy(DataIntegrityViolationException failure) {
        if (!(failure.getCause() instanceof ConstraintViolationException violation)) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(rule -> rule.constraint.equals(violation.getConstraintName()))
                .findFirst();
    }

    ErrorCode code() {
        return code;
    }

    List<ApiFieldError> fieldErrors() {
        return List.of(new ApiFieldError(field, FieldErrorCode.TAKEN));
    }
}
