package com.carservice.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.carservice.common.ValidEmail;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FieldErrorsTest {

    private record Form(
            @NotBlank @Size(min = 3, max = 5) String text,
            @ValidEmail @Size(max = 10) String email,
            @Pattern(regexp = "[0-9]+") String phone,
            @NotNull @Min(1900) Integer year,

            @Digits(integer = 10, fraction = 2) @DecimalMin("0") @DecimalMax("9999999999.99")
            BigDecimal total) {}

    private static final Form VALID = new Form("four", "a@b.test", "0744", 2017, new BigDecimal("640.50"));

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void openFactory() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeFactory() {
        factory.close();
    }

    @Test
    void namesEveryWrongFieldOnce() {
        var form = new Form(" ", "not an email at all", "abc", null, VALID.total());

        assertThat(errorsIn(form))
                .extracting(ApiFieldError::field, ApiFieldError::code)
                .containsExactly(
                        tuple("email", FieldErrorCode.TOO_LONG),
                        tuple("phone", FieldErrorCode.INVALID_FORMAT),
                        tuple("text", FieldErrorCode.REQUIRED),
                        tuple("year", FieldErrorCode.REQUIRED));
    }

    @Test
    void tellsTooShortFromTooLong() {
        assertThat(errorsIn(withText("ab"))).containsExactly(new ApiFieldError("text", FieldErrorCode.TOO_SHORT));
        assertThat(errorsIn(withText("abcdef"))).containsExactly(new ApiFieldError("text", FieldErrorCode.TOO_LONG));
    }

    @ParameterizedTest
    @CsvSource({
        "1.999, TOO_MANY_DECIMALS",
        "10.500, TOO_MANY_DECIMALS",
        "-1, OUT_OF_RANGE",
        "-0.001, OUT_OF_RANGE",
        "10000000000, OUT_OF_RANGE",
        "1e1000000000, OUT_OF_RANGE"
    })
    void reportsTheFirstProblemOfAnAmount(BigDecimal total, FieldErrorCode expected) {
        var form = new Form(VALID.text(), VALID.email(), VALID.phone(), VALID.year(), total);

        assertThat(errorsIn(form)).containsExactly(new ApiFieldError("total", expected));
    }

    @Test
    void saysWhichLineOfAListIsWrong() {
        record Line(@NotNull BigDecimal quantity) {}
        record Job(@Size(max = 3) List<@NotNull @Valid Line> lines) {}
        var good = new Line(BigDecimal.ONE);

        assertThat(errorsIn(new Job(Arrays.asList(good, null, new Line(null)))))
                .containsExactly(
                        new ApiFieldError("lines[1]", FieldErrorCode.REQUIRED),
                        new ApiFieldError("lines[2].quantity", FieldErrorCode.REQUIRED));
        assertThat(errorsIn(new Job(List.of(good, good, good, good))))
                .containsExactly(new ApiFieldError("lines", FieldErrorCode.TOO_LONG));
    }

    private static Form withText(String text) {
        return new Form(text, VALID.email(), VALID.phone(), VALID.year(), VALID.total());
    }

    private static List<ApiFieldError> errorsIn(Record request) {
        Stream<ConstraintViolation<?>> violations =
                validator.validate(request).stream().map(violation -> violation);
        return FieldErrors.in(violations);
    }
}
