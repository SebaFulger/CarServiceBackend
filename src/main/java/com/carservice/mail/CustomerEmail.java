package com.carservice.mail;

import org.jspecify.annotations.Nullable;

/**
 * An email of a shop to a customer. Unlike an {@link Email}, its subject has names in it, so whoever writes it has cleaned
 * them.
 *
 * @param from as in a setting, such as {@code CarService <mesaje@example.ro>}. Only the address is used. Empty for the one
 *     of all other emails
 * @param senderName shown instead of the address. Null for the one in the setting
 * @param answersTo null if answers go to the sender
 */
public record CustomerEmail(
        String recipient,
        String from,
        @Nullable String senderName,
        @Nullable String answersTo,
        String subject,
        String text) {}
