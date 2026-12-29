package com.carservice.tenancy;

import com.carservice.common.Ids;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.EnumSet;
import org.hibernate.annotations.IdGeneratorType;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.generator.BeforeExecutionGenerator;
import org.hibernate.generator.EventType;
import org.hibernate.generator.EventTypeSets;

/** Gives a row its id, unless it brings one along. Hibernate's own annotation would refuse such a row. */
@IdGeneratorType(NewId.Generator.class)
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@interface NewId {

    class Generator implements BeforeExecutionGenerator {

        @Override
        public Object generate(
                SharedSessionContractImplementor session, Object owner, Object current, EventType event) {
            return current == null ? Ids.next() : current;
        }

        @Override
        public EnumSet<EventType> getEventTypes() {
            return EventTypeSets.INSERT_ONLY;
        }

        @Override
        public boolean allowAssignedIdentifiers() {
            return true;
        }
    }
}
