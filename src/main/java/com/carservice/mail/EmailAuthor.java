package com.carservice.mail;

import java.util.Optional;

/** Implemented by the feature that asks for one kind of email. */
public interface EmailAuthor {

    EmailKind kind();

    /**
     * Finds out what the request means by now, and makes its link if it has one. Runs before every attempt, in the tenant
     * scope of the shop that asked, if it was one, and outside of a transaction.
     *
     * @return empty if there is nothing to say, or not any more
     */
    Optional<Email> write(QueuedEmail due);
}
