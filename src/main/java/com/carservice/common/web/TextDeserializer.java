package com.carservice.common.web;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;

/** Reads every text in a request body, unless it is marked {@link AsTyped}. */
final class TextDeserializer extends VerbatimTextDeserializer {

    @Override
    public String deserialize(JsonParser parser, DeserializationContext context) {
        String text = super.deserialize(parser, context);
        return text == null ? null : InputText.trimToNull(text);
    }
}
