package com.carservice.mail;

import com.carservice.common.Language;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Reads all texts at the start, so that a missing one is noticed then. */
@Component
class EmailTexts {

    private final Map<Language, Map<EmailText, Template>> templates = new EnumMap<>(Language.class);

    EmailTexts() {
        for (Language language : Language.values()) {
            Map<EmailText, Template> ofLanguage = new EnumMap<>(EmailText.class);
            for (EmailText text : EmailText.values()) {
                ofLanguage.put(text, read(text, language));
            }
            templates.put(language, ofLanguage);
        }
    }

    Template find(EmailText text, Language language) {
        return templates.get(language).get(text);
    }

    /** The first line is the subject, the second is empty. */
    private static Template read(EmailText text, Language language) {
        String path = "emails/" + language.name().toLowerCase(Locale.ROOT) + "/" + text.fileName();
        try {
            String[] parts = new ClassPathResource(path)
                    .getContentAsString(StandardCharsets.UTF_8)
                    .split("\n\n", 2);
            return new Template(parts[0], parts[1]);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The subject has no values: some of them come from people, and a line break would start another header. */
    record Template(String subject, String body) {

        private static final Pattern VALUE = Pattern.compile("\\{(\\w+)}");
        private static final Pattern SPACES = Pattern.compile("\\s+");

        /** Each value stays within its line, so that a name cannot pass for a paragraph of ours. */
        String bodyWith(Map<String, String> values) {
            return VALUE.matcher(body).replaceAll(found -> {
                String value = Optional.ofNullable(values.get(found.group(1)))
                        .orElseThrow(() -> new IllegalStateException("No value for " + found.group()));
                return Matcher.quoteReplacement(SPACES.matcher(value).replaceAll(" "));
            });
        }
    }
}
