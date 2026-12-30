package com.carservice.common.openapi;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The body of an answer that the endpoint writes itself, piece by piece. Its method returns nothing that would say it. */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AnswersWith {

    Class<?> value();

    /** Whether a client that has the answer already gets a 304 instead. */
    boolean unlessKnown() default false;
}
