package com.carservice.vehicle;

import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.error.ReportedAs;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;

/** Whatever lies outside is a slip, such as 0026 for 2026. */
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PossibleExpiry.Validator.class)
@ReportedAs(FieldErrorCode.OUT_OF_RANGE)
@interface PossibleExpiry {

    String message() default "must be from 1950-01-01 to 2100-12-31";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<PossibleExpiry, LocalDate> {

        private static final LocalDate FIRST = LocalDate.of(1950, 1, 1);
        private static final LocalDate LAST = LocalDate.of(2100, 12, 31);

        @Override
        public boolean isValid(LocalDate day, ConstraintValidatorContext context) {
            return day == null || !day.isBefore(FIRST) && !day.isAfter(LAST);
        }
    }
}
