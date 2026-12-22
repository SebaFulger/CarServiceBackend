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

@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidPlate.Validator.class)
@ReportedAs(FieldErrorCode.INVALID_FORMAT)
@interface ValidPlate {

    String message() default "must have 2 to 12 letters and digits";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidPlate, String> {

        @Override
        public boolean isValid(String typed, ConstraintValidatorContext context) {
            return typed == null || VehicleIdentifiers.isPlate(typed);
        }
    }
}
