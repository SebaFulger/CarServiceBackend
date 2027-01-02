package com.carservice.document;

import java.io.IOException;
import java.io.UncheckedIOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Archivo, the font of the web app. Its licence lies next to it and allows it in documents (ADR 0013). */
@Component
class PdfFonts {

    private final byte[] regular = read("Archivo-Regular.ttf");
    private final byte[] semiBold = read("Archivo-SemiBold.ttf");

    PdfFont regular(PDDocument document) throws IOException {
        return new PdfFont(document, regular);
    }

    PdfFont semiBold(PDDocument document) throws IOException {
        return new PdfFont(document, semiBold);
    }

    private static byte[] read(String file) {
        try {
            return new ClassPathResource("fonts/" + file).getContentAsByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
