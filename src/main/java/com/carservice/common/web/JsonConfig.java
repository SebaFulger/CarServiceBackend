package com.carservice.common.web;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.type.LogicalType;

/** How request bodies are read, together with the settings under {@code spring.jackson} (ADR 0003). */
@Configuration(proxyBeanMethods = false)
class JsonConfig {

    @Bean
    JsonMapperBuilderCustomizer strictInput() {
        return builder -> builder.withCoercionConfigDefaults(blankCountsAsLeftOut -> blankCountsAsLeftOut
                        .setAcceptBlankAsEmpty(true)
                        .setCoercion(CoercionInputShape.EmptyString, CoercionAction.AsNull))
                .withCoercionConfig(
                        LogicalType.Textual,
                        onlyTextIsText -> onlyTextIsText
                                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                .addModule(new SimpleModule()
                        .addDeserializer(String.class, new TextDeserializer())
                        .addDeserializer(
                                UUID.class, new StandardFormatDeserializer<>(UUID.class, StandardFormats::uuid))
                        .addDeserializer(
                                LocalDate.class,
                                new StandardFormatDeserializer<>(LocalDate.class, StandardFormats::date)));
    }
}
