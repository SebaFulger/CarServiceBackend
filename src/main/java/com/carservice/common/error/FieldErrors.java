package com.carservice.common.error;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Annotation;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.TypeMismatchException;
import tools.jackson.core.JacksonException.Reference;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;

/** Reads the contract's field errors out of what Bean Validation, Jackson and parameter binding report. */
final class FieldErrors {

    private static final Map<Class<? extends Annotation>, FieldErrorCode> CODES = Map.of(
            NotNull.class, FieldErrorCode.REQUIRED,
            NotBlank.class, FieldErrorCode.REQUIRED,
            Pattern.class, FieldErrorCode.INVALID_FORMAT,
            Min.class, FieldErrorCode.OUT_OF_RANGE,
            Max.class, FieldErrorCode.OUT_OF_RANGE,
            DecimalMin.class, FieldErrorCode.OUT_OF_RANGE,
            DecimalMax.class, FieldErrorCode.OUT_OF_RANGE,
            Digits.class, FieldErrorCode.TOO_MANY_DECIMALS);

    private static final java.util.regex.Pattern INTEGER = java.util.regex.Pattern.compile("[+-]?[0-9]+");

    private FieldErrors() {}

    /** One entry per field, the first code in the contract's order. */
    static List<ApiFieldError> in(Stream<ConstraintViolation<?>> violations) {
        Map<String, FieldErrorCode> codes = violations.collect(Collectors.toMap(
                FieldErrors::fieldOf,
                FieldErrors::codeOf,
                (one, other) -> one.compareTo(other) < 0 ? one : other,
                TreeMap::new));
        return codes.entrySet().stream()
                .map(entry -> new ApiFieldError(entry.getKey(), entry.getValue()))
                .toList();
    }

    /** Empty if the body as a whole is wrong rather than one of its fields. */
    static Optional<ApiFieldError> in(MismatchedInputException mismatch) {
        var field = new StringBuilder();
        for (Reference step : mismatch.getPath()) {
            if (step.getPropertyName() == null) {
                field.append('[').append(step.getIndex()).append(']');
            } else {
                appendName(field, step.getPropertyName());
            }
        }
        return field.isEmpty() ? Optional.empty() : Optional.of(new ApiFieldError(field.toString(), codeOf(mismatch)));
    }

    static ApiFieldError in(TypeMismatchException mismatch) {
        return new ApiFieldError(mismatch.getPropertyName(), codeOf(mismatch));
    }

    /** Spelled as the client sent it, such as lines[2].quantity. */
    private static String fieldOf(ConstraintViolation<?> violation) {
        var field = new StringBuilder();
        for (Path.Node node : violation.getPropertyPath()) {
            if (node.getIndex() != null) {
                field.append('[').append(node.getIndex()).append(']');
            }
            if (node.getKind() == ElementKind.PROPERTY || node.getKind() == ElementKind.PARAMETER) {
                appendName(field, node.getName());
            }
        }
        return field.toString();
    }

    private static void appendName(StringBuilder field, String name) {
        if (!field.isEmpty()) {
            field.append('.');
        }
        field.append(name);
    }

    private static FieldErrorCode codeOf(ConstraintViolation<?> violation) {
        Annotation constraint = violation.getConstraintDescriptor().getAnnotation();
        if (constraint instanceof Size size) {
            Object value = violation.getInvalidValue();
            int length = value instanceof Collection<?> list ? list.size() : ((CharSequence) value).length();
            return length < size.min() ? FieldErrorCode.TOO_SHORT : FieldErrorCode.TOO_LONG;
        }
        ReportedAs ownCode = constraint.annotationType().getAnnotation(ReportedAs.class);
        return ownCode != null ? ownCode.value() : CODES.get(constraint.annotationType());
    }

    private static FieldErrorCode codeOf(MismatchedInputException mismatch) {
        boolean unknownName = mismatch instanceof InvalidFormatException invalid
                && invalid.getTargetType().isEnum()
                && invalid.getValue() instanceof String;
        return unknownName ? FieldErrorCode.INVALID_VALUE : FieldErrorCode.INVALID_FORMAT;
    }

    private static FieldErrorCode codeOf(TypeMismatchException mismatch) {
        if (mismatch.getRequiredType().isEnum()) {
            return FieldErrorCode.INVALID_VALUE;
        }
        boolean tooBigForAnInteger = mismatch.getRequiredType() == Integer.class
                && INTEGER.matcher(mismatch.getValue().toString()).matches();
        return tooBigForAnInteger ? FieldErrorCode.OUT_OF_RANGE : FieldErrorCode.INVALID_FORMAT;
    }
}
