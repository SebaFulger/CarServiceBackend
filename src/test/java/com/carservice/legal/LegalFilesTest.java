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
            terms.ro 2027-02-01 bf9bb3da0b1008760acea76fc10dc16a937b55d0f96d358b1db9775d3bfe1d19
            terms.en 2027-02-01 ebb9ab4b9d58284e0d6c0e438f21f5563df0906396a2e2a43bf9ceecdee33a13
            privacy.ro 2027-02-01 f9089d23a33307e40732365229f8a6ce0ebe9cff81e510d224b442d2a235d024
            privacy.en 2027-02-01 f28e6cf54f9499eb1aa45429890cdf130bd11fbdc32a4560755b08d99cd00f8d
            data-processing.ro 2027-02-01 da1793cb56c20a3ae74a7290f1fedee338f1f57ed1bd68afa64a0ea2fdc1ebc7
            data-processing.en 2027-02-01 88fdf6c85ff229a0e3ae8aa101edf33776dfc4df19321d4d25c816fb2dea3d3b
            cookies.ro 2027-02-01 a92bcb66787360f5810d09f154b0994747bd07d021a4c5793cabd74442501e6e
            cookies.en 2027-02-01 f9d5211dd54d31784aed37e19be997c0c8aebca2641cfe32b3f0da5d24642b05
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
