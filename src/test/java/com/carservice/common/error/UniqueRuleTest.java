package com.carservice.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataIntegrityViolationException;

class UniqueRuleTest {

    @ParameterizedTest
    @CsvSource({
        "uq_users_email, EMAIL_TAKEN, email",
        "uq_vehicles_license_plate, LICENSE_PLATE_TAKEN, licensePlate",
        "uq_vehicles_vin, VIN_TAKEN, vin",
        "uq_job_templates_name, TEMPLATE_NAME_TAKEN, name"
    })
    void reportsATakenValueOnItsField(String constraint, ErrorCode code, String field) {
        assertThat(UniqueRule.brokenBy(violationOf(constraint))).hasValueSatisfying(rule -> {
            assertThat(rule.refusal().code()).isEqualTo(code);
            assertThat(rule.refusal().fieldErrors()).containsExactly(new ApiFieldError(field, FieldErrorCode.TAKEN));
        });
    }

    @Test
    void doesNotGuessForAnyOtherConstraint() {
        assertThat(UniqueRule.brokenBy(violationOf("fk_service_records_vehicle")))
                .isEmpty();
        assertThat(UniqueRule.brokenBy(new DataIntegrityViolationException("value too long")))
                .isEmpty();
    }

    private static DataIntegrityViolationException violationOf(String constraint) {
        return new DataIntegrityViolationException(
                "conflict", new ConstraintViolationException("conflict", new SQLException(), constraint));
    }
}
