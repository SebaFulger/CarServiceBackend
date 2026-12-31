package com.carservice.support;

import org.hibernate.exception.ConstraintViolationException;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;

/** What a repository throws when the database refuses a row, as far as the application looks into it. */
public final class BrokenConstraint {

    private BrokenConstraint() {}

    public static DataIntegrityViolationException named(String constraint) {
        // As it comes over the wire: a letter for each field, and a zero after its value.
        var answer = new ServerErrorMessage("SERROR\0Mconflict\0n" + constraint + "\0");
        return new DataIntegrityViolationException(
                "conflict", new ConstraintViolationException("conflict", new PSQLException(answer), null));
    }
}
