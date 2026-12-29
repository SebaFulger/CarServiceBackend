package com.carservice.document;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

/**
 * Pages of A4 that are written from top to bottom. What does not fit goes on over the next page, and nothing is cut off.
 * Sizes are in points, and heights are counted from the top.
 */
final class PdfPaper {

    static final float LEFT = 48;
    static final float WIDTH = PDRectangle.A4.getWidth() - 2 * LEFT;

    private static final float HEIGHT = PDRectangle.A4.getHeight();
    private static final float TOP = 44;
    private static final float BOTTOM = HEIGHT - 60;
    private static final float FOOT = HEIGHT - 40;
    private static final float GAP = 24;

    record Style(PdfFont font, float size, Color color) {

        float lineHeight() {
            return size * 1.4f;
        }

        float widthOf(String cleanText) {
            return font.widthOf(cleanText) * size;
        }
    }

    enum Side {
        LEFT,
        RIGHT
    }

    record Column(float width, Side side) {}

    /** Something to draw. */
    interface Drawing {
        void draw() throws IOException;
    }

    private final PDDocument document;
    private PDPageContentStream page;
    private Drawing head = () -> {};
    private float y;

    PdfPaper(PDDocument document) throws IOException {
        this.document = document;
        startPage();
    }

    /** @param head drawn first on every page that begins from now on */
    void onEachPage(Drawing head) {
        this.head = head;
    }

    int pages() {
        return document.getNumberOfPages();
    }

    float y() {
        return y;
    }

    void moveTo(float newY) {
        y = newY;
    }

    void space(float height) {
        y += height;
    }

    /** Begins another page unless this much still fits on this one. */
    void keepTogether(float height) throws IOException {
        if (y + height > BOTTOM) {
            page.close();
            startPage();
            head.draw();
        }
    }

    /** One paragraph, whatever line breaks it has. */
    void write(String text, Style style, float x, float width) throws IOException {
        for (String line : wrap(text, style, width)) {
            keepTogether(style.lineHeight());
            draw(line, style, x);
            y += style.lineHeight();
        }
    }

    /** With the line breaks of its author, but never with more than one empty line. */
    void writeParagraphs(String text, Style style) throws IOException {
        for (String paragraph : text.strip().replaceAll("\\R\\s*\\R", "\n\n").split("\\R")) {
            write(paragraph, style, LEFT, WIDTH);
        }
    }

    /** One row of a table. It stays on one page, because a cell has a few hundred letters at most. */
    void row(List<Column> columns, List<String> cells, Style style, float padding) throws IOException {
        List<List<String>> lines = new ArrayList<>();
        int highest = 0;
        for (int i = 0; i < cells.size(); i++) {
            lines.add(wrap(cells.get(i), style, columns.get(i).width()));
            highest = Math.max(highest, lines.getLast().size());
        }
        float height = highest * style.lineHeight() + 2 * padding;
        keepTogether(height);
        float top = y;
        float x = LEFT;
        for (int i = 0; i < cells.size(); i++) {
            Column column = columns.get(i);
            y = top + padding;
            for (String line : lines.get(i)) {
                draw(line, style, column.side() == Side.LEFT ? x : x + column.width() - style.widthOf(line));
                y += style.lineHeight();
            }
            x += column.width();
        }
        y = top + height;
    }

    void rule(Color color, float thickness) throws IOException {
        page.setStrokingColor(color);
        page.setLineWidth(thickness);
        page.moveTo(LEFT, HEIGHT - y);
        page.lineTo(LEFT + WIDTH, HEIGHT - y);
        page.stroke();
    }

    /** Lies behind whatever is written next. */
    void fill(Color color, float x, float width, float height) throws IOException {
        page.setNonStrokingColor(color);
        page.addRect(x, HEIGHT - y - height, width, height);
        page.fill();
    }

    void frame(Color color, float x, float width, float height) throws IOException {
        page.setStrokingColor(color);
        page.setLineWidth(1);
        page.addRect(x, HEIGHT - y - height, width, height);
        page.stroke();
    }

    void picture(BufferedImage picture, float x, float width, float height) throws IOException {
        page.drawImage(LosslessFactory.createFromImage(document, picture), x, HEIGHT - y - height, width, height);
    }

    /** Finishes the pages. Only now is it known how many there are. */
    byte[] finish(Style style, String footer, IntFunction<String> pageNumber) throws IOException {
        page.close();
        for (int number = 1; number <= pages(); number++) {
            page = new PDPageContentStream(document, document.getPage(number - 1), AppendMode.APPEND, true, true);
            y = FOOT;
            String right = style.font().clean(pageNumber.apply(number));
            float rightWidth = style.widthOf(right);
            draw(shorten(footer, style, WIDTH - rightWidth - GAP), style, LEFT);
            draw(right, style, LEFT + WIDTH - rightWidth);
            page.close();
        }
        var file = new ByteArrayOutputStream();
        document.save(file);
        return file.toByteArray();
    }

    private void startPage() throws IOException {
        var sheet = new PDPage(PDRectangle.A4);
        document.addPage(sheet);
        page = new PDPageContentStream(document, sheet);
        y = TOP;
    }

    private void draw(String cleanLine, Style style, float x) throws IOException {
        if (cleanLine.isEmpty()) {
            return;
        }
        page.beginText();
        page.setFont(style.font().font(), style.size());
        page.setNonStrokingColor(style.color());
        page.newLineAtOffset(x, HEIGHT - y - style.size());
        page.showTextWithPositioning(PdfFont.withoutLigatures(cleanLine));
        page.endText();
    }

    /** Only for what stands somewhere else in full. */
    private static String shorten(String text, Style style, float width) {
        List<String> lines = wrap(text, style, width);
        return lines.size() == 1 ? lines.getFirst() : lines.getFirst() + "…";
    }

    private static List<String> wrap(String text, Style style, float width) {
        List<String> lines = new ArrayList<>();
        var line = new StringBuilder();
        float used = 0;
        for (String word : style.font().clean(text).split("(?<= )")) {
            float wordWidth = style.widthOf(word.stripTrailing());
            if (used > 0 && used + wordWidth > width) {
                lines.add(line.toString().stripTrailing());
                line.setLength(0);
                used = 0;
            }
            // One that is longer than a line, such as a web address, is broken wherever the line ends.
            for (int letter : word.codePoints().toArray()) {
                float letterWidth = style.font().widthOf(letter) * style.size();
                if (wordWidth > width && used + letterWidth > width) {
                    lines.add(line.toString());
                    line.setLength(0);
                    used = 0;
                }
                line.appendCodePoint(letter);
                used += letterWidth;
            }
        }
        lines.add(line.toString().stripTrailing());
        return lines;
    }
}
