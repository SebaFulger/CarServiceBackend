package com.carservice.common.web;

import java.time.DateTimeException;
import java.util.function.Function;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

/** Reads an id, a date or a time from JSON. Jackson's own readers also take numbers, arrays and Base64. */
final class StandardFormatDeserializer<T> extends StdScalarDeserializer<T> {

    private final Class<T> type;
    private final transient Function<String, T> format;

    StandardFormatDeserializer(Class<T> type, Function<String, T> format) {
        super(type);
        this.type = type;
        this.format = format;
    }

    @Override
    public T deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            return type.cast(context.handleUnexpectedToken(type, parser));
        }
        String text = InputText.trimToNull(parser.getString());
        try {
            return text == null ? null : format.apply(text);
        } catch (IllegalArgumentException | DateTimeException e) {
            throw context.weirdStringException(text, type, "not in the standard format");
        }
    }
}
