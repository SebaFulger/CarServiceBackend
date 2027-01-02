package com.carservice.common.web;

import tools.jackson.core.JsonParser;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.jdk.StringDeserializer;

/**
 * Reads text as it was sent. Refuses what JSON can carry but PostgreSQL cannot store: the NUL character, and half of a
 * surrogate pair, which would turn into a question mark.
 */
class VerbatimTextDeserializer extends StringDeserializer {

    @Override
    public String deserialize(JsonParser parser, DeserializationContext context) {
        String text = super.deserialize(parser, context);
        if (text != null && !text.codePoints().allMatch(VerbatimTextDeserializer::canBeStored)) {
            throw new StreamReadException(parser, "NUL character or half of a surrogate pair in a text value");
        }
        return text;
    }

    private static boolean canBeStored(int codePoint) {
        return codePoint != 0 && Character.getType(codePoint) != Character.SURROGATE;
    }
}
