package com.carservice.common.web;

import java.time.LocalDate;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.context.annotation.Configuration;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Reads path and query parameters by the rules that hold for JSON: trimmed, blank is left out, one format per type. */
@Configuration(proxyBeanMethods = false)
class ParameterConfig implements WebMvcConfigurer {

    @Override
    public void addFormatters(FormatterRegistry registry) {
        read(registry, String.class, Function.identity());
        read(registry, Integer.class, Integer::valueOf);
        read(registry, UUID.class, StandardFormats::uuid);
        read(registry, LocalDate.class, StandardFormats::date);
    }

    private static <T> void read(FormatterRegistry registry, Class<T> type, Function<String, T> format) {
        registry.addConverter(String.class, type, sent -> {
            String text = InputText.trimToNull(sent);
            return text == null ? null : format.apply(text);
        });
    }
}
