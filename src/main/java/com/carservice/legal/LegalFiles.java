package com.carservice.legal;

import com.carservice.common.Language;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** The texts that the jar brings along. */
@Component
class LegalFiles {

    LegalFile read(LegalDocumentKind kind, Language language) {
        try {
            return LegalFile.parse(
                    new ClassPathResource(pathOf(kind, language)).getContentAsString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String pathOf(LegalDocumentKind kind, Language language) {
        return "texts/legal/" + spelled(kind).replace('_', '-') + "." + spelled(language) + ".md";
    }

    private static String spelled(Enum<?> name) {
        return name.name().toLowerCase(Locale.ROOT);
    }
}
