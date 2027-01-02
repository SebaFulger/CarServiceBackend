package com.carservice.common.error;

import java.util.Arrays;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;

/** What the database lets only one row have, and how the API reports each of these rules. */
public enum UniqueRule {
    EMAIL("uq_users_email", ErrorCode.EMAIL_TAKEN, "email"),
    LICENSE_PLATE("uq_vehicles_license_plate", ErrorCode.LICENSE_PLATE_TAKEN, "licensePlate"),
    VIN("uq_vehicles_vin", ErrorCode.VIN_TAKEN, "vin"),
    TEMPLATE_NAME("uq_job_templates_name", ErrorCode.TEMPLATE_NAME_TAKEN, "name"),
    MECHANIC("ex_appointments_mechanic", ErrorCode.MECHANIC_BUSY, "startTime"),
    SHOP_SETTINGS("uq_shop_settings_shop", ErrorCode.STALE_VERSION, null),
    TERMS("uq_terms_acceptances_version", ErrorCode.STALE_VERSION, null);

    private final String constraint;
    private final ErrorCode code;
    private final @Nullable String field;

    UniqueRule(String constraint, ErrorCode code, @Nullable String field) {
        this.constraint = constraint;
        this.code = code;
        this.field = field;
    }

    /** Empty for any other constraint: that is a bug on our side, not something the client can fix. */
    static Optional<UniqueRule> brokenBy(DataIntegrityViolationException failure) {
        return Arrays.stream(values()).filter(rule -> rule.isBrokenBy(failure)).findFirst();
    }

    public boolean isBrokenBy(DataIntegrityViolationException failure) {
        return constraint.equals(brokenConstraint(failure));
    }

    /** From the driver. Hibernate does not name an exclusion constraint. */
    private static @Nullable String brokenConstraint(DataIntegrityViolationException failure) {
        ServerErrorMessage answer = failure.getMostSpecificCause() instanceof PSQLException refused
                ? refused.getServerErrorMessage()
                : null;
        return answer == null ? null : answer.getConstraint();
    }

    ApiException refusal() {
        return field == null ? new ApiException(code) : ApiException.taken(code, field);
    }
}
