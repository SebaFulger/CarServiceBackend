package com.carservice.document;

import com.carservice.common.Language;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Reads all texts at the start, so that a missing one is noticed then. */
@Component
class DocumentTexts {

    private static final Set<String> KEYS =
            Arrays.stream(DocumentText.values()).map(DocumentText::key).collect(Collectors.toUnmodifiableSet());

    private final Map<Language, Map<String, String>> texts = new EnumMap<>(Language.class);

    DocumentTexts() {
        for (Language language : Language.values()) {
            Map<String, String> ofLanguage = read(language);
            if (!ofLanguage.keySet().equals(KEYS)) {
                throw new IllegalStateException("The texts in " + language + " are not the ones that documents need");
            }
            texts.put(language, ofLanguage);
        }
    }

    /** One for each document, because Java's formats of numbers cannot be shared between threads. */
    Wording in(Language language) {
        return new Wording(language, texts.get(language));
    }

    private static Map<String, String> read(Language language) {
        String path = "texts/" + language.name().toLowerCase(Locale.ROOT) + ".json";
        try (InputStream file = new ClassPathResource(path).getInputStream()) {
            return new JsonMapper().readValue(file, new TypeReference<>() {});
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
