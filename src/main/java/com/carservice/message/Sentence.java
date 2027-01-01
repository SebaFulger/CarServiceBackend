package com.carservice.message;

import java.util.Map;

/**
 * What a customer has to know, before it is clear which way it goes: an SMS has room for less.
 *
 * @param values for the names in braces. The type of work is as the shop has typed it
 */
record Sentence(MessageText text, Map<String, String> values) {

    static final String WORK = "work";
}
