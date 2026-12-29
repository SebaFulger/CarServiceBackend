package com.carservice.common.error;

import java.util.Arrays;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/** The unique rules that live in the database, and how the API reports each of them. */
public enum UniqueRule {
    EMAIL("uq_users_email", ErrorCode.EMAIL_TAKEN, "email"),
    LICENSE_PLATE("uq_vehicles_license_plate", ErrorCode.LICENSE_PLATE_TAKEN, "licensePlate"),
    VIN("uq_vehicles_vin", ErrorCode.VIN_TAKEN, "vin"),
    TEMPLATE_NAME("uq_job_templates_name", ErrorCode.TEMPLATE_NAME_TAKEN, "name");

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
        return Arrays.stream(values()).filter(rule -> rule.isBrokenBy(failure)).findFirst();
    }

    public boolean isBrokenBy(DataIntegrityViolationException failure) {
        return failure.getCause() instanceof ConstraintViolationException violation
                && constraint.equals(violation.getConstraintName());
    }

    ApiException refusal() {
        return ApiException.taken(code, field);
    }
}
