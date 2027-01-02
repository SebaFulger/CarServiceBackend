package com.carservice.common.openapi;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The values that the contract lists for a text in an answer, where the code would let others through. */
@Target(ElementType.TYPE_USE)
@Retention(RetentionPolicy.RUNTIME)
public @interface OneOf {

    /** Each value is spelled as its {@code toString()}. */
    Class<? extends Enum<?>> value();
}
