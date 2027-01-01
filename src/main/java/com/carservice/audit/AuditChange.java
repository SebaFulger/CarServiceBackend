package com.carservice.audit;

import com.carservice.common.openapi.OneOf;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** One field that changed. {@link AuditField} says whether its values may be kept. One it does not know has none. */
@JsonInclude(JsonInclude.Include.NON_NULL)
record AuditChange(
        @OneOf(AuditField.class) String field,
        @Nullable String before,
        @Nullable String after) {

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
        return AuditField.named(field).filter(AuditField::keepsValues).isPresent()
                ? new AuditChange(field, textOf(before), textOf(after))
                : new AuditChange(field, null, null);
    }

    /** Of a list only how long it is: what it holds may name a person. */
    private static @Nullable String textOf(@Nullable Object value) {
        return value instanceof Collection<?> list ? String.valueOf(list.size()) : Objects.toString(value, null);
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
