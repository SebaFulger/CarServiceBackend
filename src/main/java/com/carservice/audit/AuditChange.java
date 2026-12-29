package com.carservice.audit;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * One field that changed. Its values are kept only if they can never say anything about a person (ADR 0010), so that an
 * erasure has nothing to remove from the log.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record AuditChange(
        String field, @Nullable String before, @Nullable String after) {

    private static final Set<String> FIELDS_WITH_VALUES = Set.of(
            "active",
            "currency",
            "customerId",
            "emailConsent",
            "inspectionExpiresOn",
            "insuranceExpiresOn",
            "labourRate",
            "language",
            "marketingConsent",
            "mechanicId",
            "mileageKm",
            "roadTaxExpiresOn",
            "role",
            "serviceDate",
            "smsConsent",
            "total");

    /**
     * Compares two states field by field. The fields are named as in the API, because the records are.
     *
     * @param before null for something new
     * @param after null for something that is gone
     */
    static <T extends Record> List<AuditChange> between(@Nullable T before, @Nullable T after) {
        Record any = before != null ? before : Objects.requireNonNull(after);
        return Arrays.stream(any.getClass().getRecordComponents())
                .filter(field -> !Objects.equals(valueOf(field, before), valueOf(field, after)))
                .map(field -> of(field.getName(), valueOf(field, before), valueOf(field, after)))
                .toList();
    }

    private static AuditChange of(String field, @Nullable Object before, @Nullable Object after) {
        return FIELDS_WITH_VALUES.contains(field)
                ? new AuditChange(field, Objects.toString(before, null), Objects.toString(after, null))
                : new AuditChange(field, null, null);
    }

    private static @Nullable Object valueOf(RecordComponent field, @Nullable Record state) {
        if (state == null) {
            return null;
        }
        try {
            // The records belong to other packages, and are not public.
            field.getAccessor().setAccessible(true);
            return field.getAccessor().invoke(state);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
