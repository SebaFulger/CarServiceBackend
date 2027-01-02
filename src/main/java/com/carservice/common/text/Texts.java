package com.carservice.common.text;

import com.carservice.common.Language;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * What one part of the API says to people, in every language. All of it is read at the start, so that a text that is
 * missing or that nobody needs is noticed then.
 *
 * @param <K> one constant for each text. The files spell PAGE_OF as {@code pageOf}
 */
public final class Texts<K extends Enum<K>> {

    private final Map<Language, Map<K, String>> texts = new EnumMap<>(Language.class);

    /** @param name of the files, as in {@code texts/<name>.ro.json} */
    public Texts(String name, Class<K> keys) {
        for (Language language : Language.values()) {
            texts.put(language, ofLanguage(name, keys, language));
        }
    }

    public String in(Language language, K text) {
        return texts.get(language).get(text);
    }

    private static <K extends Enum<K>> Map<K, String> ofLanguage(String name, Class<K> keys, Language language) {
        Map<String, String> file = read(name, language);
        Map<K, String> byKey = new EnumMap<>(keys);
        for (K key : keys.getEnumConstants()) {
            String text = file.remove(spelled(key));
            if (text == null) {
                throw new IllegalStateException("There is no text for " + key + " in " + language);
            }
            byKey.put(key, text);
        }
        if (!file.isEmpty()) {
            throw new IllegalStateException("Nobody needs " + file.keySet() + " in " + language);
        }
        return byKey;
    }

    private static Map<String, String> read(String name, Language language) {
        String path = "texts/" + name + "." + language.name().toLowerCase(Locale.ROOT) + ".json";
        try (InputStream file = new ClassPathResource(path).getInputStream()) {
            return new JsonMapper().readValue(file, new TypeReference<>() {});
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String spelled(Enum<?> key) {
        return StringUtils.uncapitalize(Arrays.stream(key.name().split("_"))
                .map(word -> StringUtils.capitalize(word.toLowerCase(Locale.ROOT)))
                .collect(Collectors.joining()));
    }
}
