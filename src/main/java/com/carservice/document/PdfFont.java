package com.carservice.document;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/** One font inside one document. PDFBox refuses a letter that the font does not have, so texts are cleaned first. */
final class PdfFont {

    private static final String UNKNOWN = "?";

    private final PDFont font;
    private final TrueTypeFont letters;
    private final CmapLookup glyphs;
    private final Map<Integer, Float> widths = new HashMap<>();

    PdfFont(PDDocument document, byte[] file) throws IOException {
        this.letters = new TTFParser().parse(new RandomAccessReadBuffer(file));
        document.registerTrueTypeFontForClosing(letters);
        this.glyphs = letters.getUnicodeCmapLookup();
        this.font = PDType0Font.load(document, letters, true);
    }

    PDFont font() {
        return font;
    }

    /** What the font can show of one line. Accents are joined with their letter, as the font has them. */
    String clean(String line) {
        var clean = new StringBuilder(line.length());
        Normalizer.normalize(line, Normalizer.Form.NFC).codePoints().forEach(letter -> {
            if (Character.isWhitespace(letter) || Character.isSpaceChar(letter)) {
                clean.append(' ');
            } else if (has(letter)) {
                clean.appendCodePoint(letter);
            } else if (!isPartOfAnother(letter)) {
                clean.append(UNKNOWN);
            }
        });
        return clean.toString();
    }

    /** In points, at a size of one point. */
    float widthOf(String cleanText) {
        float width = 0;
        for (int i = 0; i < cleanText.length(); i += Character.charCount(cleanText.codePointAt(i))) {
            width += widthOf(cleanText.codePointAt(i));
        }
        return width;
    }

    float widthOf(int letter) {
        return widths.computeIfAbsent(letter, this::readWidth);
    }

    /**
     * In parts that end after each f. PDFBox would draw "ffi" as one glyph, and nobody could find or copy the word any
     * more, because the font does not say which letters that glyph stands for.
     */
    static Object[] withoutLigatures(String cleanText) {
        List<Object> parts = new ArrayList<>();
        int start = 0;
        for (int f = cleanText.indexOf('f'); f >= 0; f = cleanText.indexOf('f', start)) {
            parts.add(cleanText.substring(start, f + 1));
            start = f + 1;
        }
        parts.add(cleanText.substring(start));
        return parts.toArray();
    }

    private boolean has(int letter) {
        return glyphs.getGlyphId(letter) != 0;
    }

    private float readWidth(int letter) {
        try {
            return (float) letters.getAdvanceWidth(glyphs.getGlyphId(letter)) / letters.getUnitsPerEm();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Such as the joiners inside an emoji, which are nothing by themselves. */
    private static boolean isPartOfAnother(int letter) {
        return switch (Character.getType(letter)) {
            case Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT, Character.CONTROL -> true;
            default -> false;
        };
    }
}
