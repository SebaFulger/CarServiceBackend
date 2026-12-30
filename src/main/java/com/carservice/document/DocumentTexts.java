package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.common.text.Texts;
import org.springframework.stereotype.Component;

@Component
class DocumentTexts {

    private final Texts<DocumentText> texts = new Texts<>("documents", DocumentText.class);

    /** One for each document, because Java's formats of numbers cannot be shared between threads. */
    Wording in(Language language) {
        return new Wording(language, texts);
    }
}
