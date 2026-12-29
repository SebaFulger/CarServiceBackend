package com.carservice.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuditChangeTest {

    private record Work(LocalDate serviceDate, BigDecimal total, String description, String somethingNew) {}

    private static final Work WORK =
            new Work(LocalDate.parse("2026-01-15"), new BigDecimal("1980.50"), "Pentru Ana Pop", null);

    @Test
    void keepsTheValuesOfHarmlessFieldsAndOnlyTheNamesOfTheOthers() {
        var corrected = new Work(LocalDate.parse("2026-01-15"), new BigDecimal("2230.00"), "Pentru Dan Pop", null);

        assertThat(AuditChange.between(WORK, corrected))
                .containsExactly(
                        new AuditChange("total", "1980.50", "2230.00"), new AuditChange("description", null, null));
    }

    @Test
    void saysOfAListOnlyHowLongItIs() {
        record Job(List<String> lines) {}

        assertThat(AuditChange.between(new Job(List.of("Ulei")), new Job(List.of("Filtru", "Pentru Ana Pop"))))
                .containsExactly(new AuditChange("lines", "1", "2"));
        assertThat(AuditChange.between(new Job(List.of("Ulei")), new Job(List.of("Filtru"))))
                .containsExactly(new AuditChange("lines", "1", "1"));
    }

    /** Whoever adds a field has to decide that it may be kept. Until then it is not. */
    @Test
    void keepsNoValueOfAFieldItDoesNotKnow() {
        var filledIn = new Work(WORK.serviceDate(), WORK.total(), WORK.description(), "Ana Pop");

        assertThat(AuditChange.between(WORK, filledIn)).containsExactly(new AuditChange("somethingNew", null, null));
    }

    @Test
    void namesWhatSomethingNewBeganWithAndWhatSomethingGoneHad() {
        assertThat(AuditChange.between(null, WORK))
                .containsExactly(
                        new AuditChange("serviceDate", null, "2026-01-15"),
                        new AuditChange("total", null, "1980.50"),
                        new AuditChange("description", null, null));
        assertThat(AuditChange.between(WORK, null))
                .contains(new AuditChange("total", "1980.50", null), new AuditChange("description", null, null));
    }

    @Test
    void findsNothingWhereNothingDiffers() {
        assertThat(AuditChange.between(WORK, WORK)).isEmpty();
    }
}
