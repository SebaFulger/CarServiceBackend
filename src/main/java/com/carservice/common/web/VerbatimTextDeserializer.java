package com.carservice.common.web;

import tools.jackson.core.JsonParser;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.jdk.StringDeserializer;

/** Reads text as it was sent. Refuses the NUL character, which JSON can carry but PostgreSQL cannot store. */
class VerbatimTextDeserializer extends StringDeserializer {

    @Override
    public String deserialize(JsonParser parser, DeserializationContext context) {
        String text = super.deserialize(parser, context);
        if (text != null && text.indexOf('\0') >= 0) {
            throw new StreamReadException(parser, "NUL character in a text value");
        }
        return text;
    }
}
