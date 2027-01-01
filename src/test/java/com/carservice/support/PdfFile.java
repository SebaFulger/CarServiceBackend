package com.carservice.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/** A PDF as whoever opens it sees it. */
public final class PdfFile {

    private final List<String> pages = new ArrayList<>();
    private final List<TextPosition> letters = new ArrayList<>();
    private final String metadata;
    private final long pictures;

    private PdfFile(byte[] file) {
        try (PDDocument document = Loader.loadPDF(file)) {
            var reader = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) throws IOException {
                    letters.addAll(positions);
                    super.writeString(text, positions);
                }
            };
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                reader.setStartPage(page);
                reader.setEndPage(page);
                pages.add(reader.getText(document));
            }
            var about = document.getDocumentInformation();
            metadata = about.getMetadataKeys().stream()
                            .map(key -> key + "=" + about.getPropertyStringValue(key))
                            .collect(Collectors.joining("\n"))
                    + "\nlanguage=" + document.getDocumentCatalog().getLanguage();
            pictures = StreamSupport.stream(document.getPages().spliterator(), false)
                    .mapToLong(PdfFile::picturesOf)
                    .sum();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static PdfFile of(byte[] file) {
        return new PdfFile(file);
    }

    /** What can be found and copied, page by page. */
    public List<String> pages() {
        return pages;
    }

    /** All pages, with one space for each gap, because a long text is broken wherever its line ends. */
    public String text() {
        return String.join("\n", pages).replaceAll("\\s+", " ");
    }

    /** Title, author and the like, one in each line. */
    public String metadata() {
        return metadata;
    }

    public long pictures() {
        return pictures;
    }

    /** Whether no letter lies beyond an edge of its page. */
    public boolean fitsOnItsPages() {
        return letters.stream()
                .allMatch(letter -> letter.getXDirAdj() >= 0
                        && letter.getXDirAdj() + letter.getWidthDirAdj() <= letter.getPageWidth()
                        && letter.getYDirAdj() - letter.getHeightDir() >= 0
                        && letter.getYDirAdj() <= letter.getPageHeight());
    }

    private static long picturesOf(PDPage page) {
        return StreamSupport.stream(page.getResources().getXObjectNames().spliterator(), false)
                .map(COSName::getName)
                .count();
    }
}
