package com.carservice.common;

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
import java.util.regex.Pattern;

/**
 * An address that every mail server takes: letters without diacritics, digits and the usual signs, and a dot in the
 * domain (ADR 0012). Bean Validation's own {@code @Email} accepts {@code ana@localhost} and {@code fără@exemplu.ro}.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidEmail.Validator.class)
@ReportedAs(FieldErrorCode.INVALID_FORMAT)
public @interface ValidEmail {

    int MAX_LENGTH = 254;

    String REGEX = "^(?=[^@]{1,64}@)[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(\\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*"
            + "@([A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z][A-Za-z0-9-]{0,61}[A-Za-z0-9]$";

    String message() default "is not an email address that every mail server takes";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidEmail, String> {

        private static final Pattern FORM = Pattern.compile(REGEX);

        /** Text over the limit is somebody else's to refuse. Thousands of labels would overflow the stack here. */
        @Override
        public boolean isValid(String typed, ConstraintValidatorContext context) {
            return typed == null
                    || typed.length() > MAX_LENGTH
                    || FORM.matcher(typed).matches();
        }
    }
}
