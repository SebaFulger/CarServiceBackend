package com.carservice.legal;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Language;
import com.carservice.common.Sha256;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.core.io.ClassPathResource;

/** The texts that ship. What they say is for a lawyer, and only their form is looked at here. */
class LegalFilesTest {

    /**
     * Whoever changes a text also changes its line here, and decides: a new version has to be approved by a lawyer and accepted
     * by every shop again. A comma needs none.
     */
    private static final String FINGERPRINTS = """
            terms.ro 2027-02-01 c336f646bb597876e40b1198a13af6d838fa2cc1a236ac7cf9ae66c53399792a
            terms.en 2027-02-01 cd40ca8e3b3c1b6ef6a0b62ec3eef2851b82560e30de502afdee709f8f859cb3
            privacy.ro 2027-02-01 b8f5867bf0e4853049fe9846cf1f3f81d221b1e19237ffaab25c114ca03f8037
            privacy.en 2027-02-01 09db7f00345daa108745fb1e54e6135df244f38005d1bbfafcea60521ce3bec3
            data-processing.ro 2027-02-01 e5d5052e5a2f41b5dd46f68ba69e0c93f86bf9aa0002f09b5b2ebd5932d40940
            data-processing.en 2027-02-01 7a20b4d935f6d0510dc66f03c1304993ca2c2467585613d6254be08df62e3551
            cookies.ro 2027-02-01 cd568932fdc2b6b084b03cc9c8212dd870bcdf771b1c9973601cb2ac64ce058a
            cookies.en 2027-02-01 68f57346cc218a229be9122000af18e86f137337531ea2af7b099083a8d6228d
            """;

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\w+}");

    private final LegalFiles files = new LegalFiles();

    @Test
    void areTheOnesThatSomebodyHasDecidedAbout() {
        List<String> found = Stream.of(LegalDocumentKind.values())
                .flatMap(kind -> Stream.of(Language.values()).map(language -> fingerprintOf(kind, language)))
                .toList();

        assertThat(found).containsExactlyElementsOf(FINGERPRINTS.lines().toList());
    }

    /** Line by line: what it is, the names in braces, the condition before it and whether a question is open. */
    @ParameterizedTest
    @EnumSource(LegalDocumentKind.class)
    void haveTheSameFormInBothLanguages(LegalDocumentKind kind) {
        LegalFile romanian = files.read(kind, Language.RO);
        LegalFile english = files.read(kind, Language.EN);

        assertThat(english.version()).isEqualTo(romanian.version());
        assertThat(formOf(english)).isEqualTo(formOf(romanian));
        assertThat(romanian.sections(processor -> true)).hasSizeGreaterThan(3);
    }

    private static List<String> formOf(LegalFile file) {
        return file.lines().stream()
                .map(line -> line.onlyWith() + " " + markOf(line.text()) + " " + cellsIn(line.text()) + " "
                        + PLACEHOLDER
                                .matcher(line.text())
                                .results()
                                .map(found -> found.group())
                                .sorted()
                                .toList()
                        + " " + line.text().contains("[De verificat"))
                .toList();
    }

    private static String markOf(String line) {
        return Stream.of("### ", "## ", "- ", "| ", "|-")
                .filter(line::startsWith)
                .findFirst()
                .orElse(line.isEmpty() ? "nothing" : "paragraph");
    }

    private static long cellsIn(String line) {
        return line.chars().filter(letter -> letter == '|').count();
    }

    private String fingerprintOf(LegalDocumentKind kind, Language language) {
        String path = LegalFiles.pathOf(kind, language);
        try {
            String text = new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
            return path.replace("texts/legal/", "").replace(".md", "") + " "
                    + files.read(kind, language).version() + " " + Sha256.hex(text);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
