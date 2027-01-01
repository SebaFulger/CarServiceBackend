package com.carservice.common.web;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.springframework.boot.http.converter.autoconfigure.ServerHttpMessageConvertersCustomizer;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.type.LogicalType;

/** How bodies are read and written, together with the settings under {@code spring.jackson} (ADR 0003). */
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
                // Without the seconds that Java adds, so that a time is spelled the same in both directions.
                .withConfigOverride(LocalTime.class, time -> time.setFormat(JsonFormat.Value.forPattern("HH:mm")))
                .addModule(new SimpleModule()
                        .addDeserializer(String.class, new TextDeserializer())
                        .addDeserializer(
                                UUID.class, new StandardFormatDeserializer<>(UUID.class, StandardFormats::uuid))
                        .addDeserializer(
                                LocalDate.class,
                                new StandardFormatDeserializer<>(LocalDate.class, StandardFormats::date))
                        .addDeserializer(
                                LocalTime.class,
                                new StandardFormatDeserializer<>(LocalTime.class, StandardFormats::time)));
    }

    /**
     * Bodies are JSON and nothing else. Spring adds a converter for every format it finds a library for, and springdoc
     * brings one for YAML, which knows none of the rules above. Springdoc sends its document as plain bytes.
     */
    @Bean
    ServerHttpMessageConvertersCustomizer jsonOnly() {
        return converters -> converters.configureMessageConvertersList(
                all -> all.removeIf(converter -> !(converter instanceof JacksonJsonHttpMessageConverter
                        || converter instanceof ByteArrayHttpMessageConverter)));
    }
}
