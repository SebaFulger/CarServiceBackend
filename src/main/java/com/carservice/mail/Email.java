package com.carservice.mail;

import com.carservice.common.Language;
import java.util.Map;

/** @param values fill in the names in braces. {@code site}, the address of the web app, and
 *     {@code support}, whom to write to, are always there. */
public record Email(EmailText text, Language language, Map<String, String> values) {}
