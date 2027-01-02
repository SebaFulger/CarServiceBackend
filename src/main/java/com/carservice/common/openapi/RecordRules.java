package com.carservice.common.openapi;

import com.carservice.common.ValidEmail;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.RefUtils;
import io.swagger.v3.oas.models.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.lang.annotation.Annotation;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Six rules springdoc does not know. A response always has every property that is not {@link Nullable}. Required text
 * in a request has at least one character, because blank counts as left out. An email has a pattern, which says that
 * already. A yes or no that is left out means no. {@link OneOf} lists values, and
 * {@link UnlessSent} is a default.
 */
class RecordRules implements ModelConverter {

    @Override
    public @Nullable Schema<?> resolve(
            AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        if (!chain.hasNext()) {
            return null;
        }
        Schema<?> schema = chain.next().resolve(type, context, chain);
        Class<?> described = Json.mapper().constructType(type.getType()).getRawClass();
        if (schema != null && described.isRecord()) {
            Schema<?> definition = definition(schema, context);
            requireText(described, definition);
            if (described.getSimpleName().endsWith("Request")) {
                describeEmails(described, definition);
                setOffUnlessSent(described, definition);
                describeDefaults(described, definition);
            } else {
                definition.setRequired(alwaysPresent(described));
                listValues(described, definition);
            }
        }
        return schema;
    }

    private static Schema<?> definition(Schema<?> schema, ModelConverterContext context) {
        if (schema.get$ref() == null) {
            return schema;
        }
        String name = RefUtils.extractSimpleName(schema.get$ref()).getLeft().toString();
        return context.getDefinedModels().get(name);
    }

    private static List<String> alwaysPresent(Class<?> response) {
        return Arrays.stream(response.getRecordComponents())
                .filter(component -> !has(component, Nullable.class))
                .map(RecordComponent::getName)
                .toList();
    }

    private static void requireText(Class<?> request, Schema<?> definition) {
        Arrays.stream(request.getRecordComponents())
                .filter(component -> has(component, NotBlank.class) && !has(component, ValidEmail.class))
                .map(component -> definition.getProperties().get(component.getName()))
                .filter(text -> text.getMinLength() == null || text.getMinLength() == 0)
                .forEach(text -> text.setMinLength(1));
    }

    private static void describeEmails(Class<?> request, Schema<?> definition) {
        Arrays.stream(request.getRecordComponents())
                .filter(component -> has(component, ValidEmail.class))
                .forEach(component ->
                        definition.getProperties().get(component.getName()).setPattern(ValidEmail.REGEX));
    }

    @SuppressWarnings("unchecked")
    private static void listValues(Class<?> response, Schema<?> definition) {
        Arrays.stream(response.getRecordComponents())
                .filter(component -> has(component, OneOf.class))
                .forEach(component -> {
                    Class<? extends Enum<?>> values = component
                            .getAnnotatedType()
                            .getAnnotation(OneOf.class)
                            .value();
                    var text = (Schema<String>) definition.getProperties().get(component.getName());
                    text.setEnum(Arrays.stream(values.getEnumConstants())
                            .map(Enum::toString)
                            .toList());
                });
    }

    private static void setOffUnlessSent(Class<?> request, Schema<?> definition) {
        Arrays.stream(request.getRecordComponents())
                .filter(component -> component.getType() == Boolean.class && !has(component, NotNull.class))
                .forEach(component ->
                        definition.getProperties().get(component.getName()).setDefault(false));
    }

    private static void describeDefaults(Class<?> request, Schema<?> definition) {
        Arrays.stream(request.getRecordComponents())
                .filter(component -> has(component, UnlessSent.class))
                .forEach(component -> definition
                        .getProperties()
                        .get(component.getName())
                        .setDefault(component
                                .getAnnotatedType()
                                .getAnnotation(UnlessSent.class)
                                .value()));
    }

    private static boolean has(RecordComponent component, Class<? extends Annotation> annotation) {
        return component.getAnnotatedType().isAnnotationPresent(annotation);
    }
}
