package com.carservice.legal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class LegalTextsTest {

    private static final String APPROVED = "2027-01-01";

    private final LegalFiles files = mock();

    @BeforeEach
    void writeTwoShortTexts() {
        when(files.read(any(), eq(Language.RO)))
                .thenReturn(textOf("2027-01-01", "Ține {operator}.\n\n?storage Fișiere la {storage}."));
        when(files.read(any(), eq(Language.EN)))
                .thenReturn(textOf("2027-01-01", "Run by {operator}.\n\n?storage Files with {storage}."));
    }

    @Test
    void isFinalOnceNothingIsMissing() {
        LegalTexts texts = texts(settings("Noi SRL", "Depozit SA", null, APPROVED), Processor.STORAGE);

        assertThat(texts.find(LegalDocumentKind.TERMS, Language.RO))
                .isEqualTo(new LegalDocumentResponse(
                        LegalDocumentKind.TERMS,
                        LocalDate.parse("2027-01-01"),
                        false,
                        "Titlu",
                        List.of(new LegalSection(
                                null,
                                List.of(
                                        LegalBlock.paragraph("Ține Noi SRL."),
                                        LegalBlock.paragraph("Fișiere la Depozit SA."))))));
        assertThat(texts.versionToAccept()).contains(LocalDate.parse("2027-01-01"));
    }

    /** Each of these alone. */
    @Test
    void isADraftUntilThen() {
        assertDraft(texts(settings(null, "Depozit SA", null, APPROVED)));
        assertDraft(texts(settings(" ", "Depozit SA", null, APPROVED)));
        assertDraft(texts(settings("Noi SRL", null, null, APPROVED), Processor.STORAGE));
        assertDraft(texts(settings("Noi SRL", "Depozit SA", null, APPROVED), Processor.ERRORS));
        assertDraft(texts(settings("Noi SRL", "Depozit SA", null, null)));
        assertDraft(texts(settings("Noi SRL", "Depozit SA", null, "2026-12-31")));
        // With a slip in the year it would approve what nobody has written yet.
        assertDraft(texts(settings("Noi SRL", "Depozit SA", null, "2072-01-01")));
        when(files.read(LegalDocumentKind.COOKIES, Language.EN))
                .thenReturn(textOf("2027-01-01", "[De verificat: ceva.]"));
        assertDraft(texts(settings("Noi SRL", "Depozit SA", null, APPROVED)));
    }

    /** Also if only the page about cookies has changed, because the mark is for all of them. */
    @Test
    void isADraftAgainOnceOneTextIsNewer() {
        for (Language language : Language.values()) {
            when(files.read(LegalDocumentKind.COOKIES, language)).thenReturn(textOf("2027-03-01", "Nou."));
        }

        assertDraft(texts(settings("Noi SRL", "Depozit SA", null, APPROVED)));

        LegalTexts approved = texts(settings("Noi SRL", "Depozit SA", null, "2027-03-01"));
        assertThat(approved.versionToAccept()).contains(LocalDate.parse("2027-01-01"));
    }

    @Test
    void asksForTheNewerOfTermsAndProcessingAgreement() {
        for (Language language : Language.values()) {
            when(files.read(LegalDocumentKind.DATA_PROCESSING, language)).thenReturn(textOf("2027-02-01", "Nou."));
        }

        assertThat(texts(settings("Noi SRL", "Depozit SA", null, "2027-02-01")).versionToAccept())
                .contains(LocalDate.parse("2027-02-01"));
    }

    @Test
    void showsWhatIsNotFilledIn() {
        LegalTexts texts = texts(settings(null, null, null, null), Processor.STORAGE);

        assertThat(paragraphs(texts, Language.RO)).containsExactly("Ține [necompletat].", "Fișiere la [necompletat].");
        assertThat(paragraphs(texts, Language.EN))
                .containsExactly("Run by [not filled in].", "Files with [not filled in].");
    }

    /** The name of a company cannot make another column. */
    @Test
    void fillsACellAndNotTheLine() {
        when(files.read(eq(LegalDocumentKind.PRIVACY), any()))
                .thenReturn(textOf("2027-01-01", "| Cine |\n|---|\n| {operator} |"));

        assertThat(texts(settings("A | B\n# C", "Depozit SA", null, APPROVED))
                        .find(LegalDocumentKind.PRIVACY, Language.RO)
                        .sections()
                        .getFirst()
                        .blocks())
                .containsExactly(LegalBlock.table(List.of("Cine"), List.of(List.of("A | B # C"))));
    }

    /** The API does not know who copies the backups, so the name alone says that somebody does. */
    @Test
    void namesWhoeverHasTheBackupsOnceTheirNameIsThere() {
        when(files.read(eq(LegalDocumentKind.PRIVACY), any()))
                .thenReturn(textOf("2027-01-01", "?backups Copii la {backups}.\nGata."));

        assertThat(paragraphs(texts(settings("Noi SRL", null, null, APPROVED)), LegalDocumentKind.PRIVACY))
                .containsExactly("Gata.");
        assertThat(paragraphs(texts(settings("Noi SRL", null, "Cloud SA", APPROVED)), LegalDocumentKind.PRIVACY))
                .containsExactly("Copii la Cloud SA.", "Gata.");
    }

    /** Only the web app or the phone apps may use it, and the API knows neither. */
    @Test
    void namesWhoeverGetsReportsOfErrorsOnceTheirNameIsThere() {
        when(files.read(eq(LegalDocumentKind.PRIVACY), any()))
                .thenReturn(textOf("2027-01-01", "?errors Rapoarte la {errorReports}.\nGata."));
        var settings = new LegalProperties(
                "Noi SRL",
                "RO1",
                "J12",
                "Cluj",
                "a@b.test",
                "Server SA",
                "Mail SA",
                null,
                null,
                "Sentry, Germania",
                LocalDate.parse(APPROVED));

        LegalTexts texts = texts(settings);

        assertThat(paragraphs(texts, LegalDocumentKind.PRIVACY))
                .containsExactly("Rapoarte la Sentry, Germania.", "Gata.");
        assertThat(texts.versionToAccept()).isPresent();
        assertThat(paragraphs(texts(settings("Noi SRL", null, null, APPROVED)), LegalDocumentKind.PRIVACY))
                .containsExactly("Gata.");
    }

    @Test
    void saysInTheLogWhatIsMissing(CapturedOutput log) {
        texts(settings(null, "Depozit SA", null, "2072-01-01"));

        assertThat(log)
                .contains("APP_LEGAL_OPERATOR")
                .contains("APP_LEGAL_APPROVED of 2027-01-01, which is the newest text, and not of 2072-01-01");
    }

    /** As every server begins. */
    @Test
    void saysOnlyWhichVersionWasNeverApproved(CapturedOutput log) {
        texts(settings("Noi SRL", "Depozit SA", null, null));

        assertThat(log).contains("Missing: [APP_LEGAL_APPROVED of 2027-01-01, which is the newest text]");
    }

    @Test
    void doesNotStartWithATextThatIsWrong() {
        when(files.read(LegalDocumentKind.TERMS, Language.EN)).thenReturn(textOf("2027-01-02", "Other."));
        assertThatIllegalStateException().isThrownBy(() -> texts(settings("Noi SRL", null, null, APPROVED)));

        when(files.read(LegalDocumentKind.TERMS, Language.EN)).thenReturn(textOf("2027-01-01", "?sms By {nobody}."));
        assertThatIllegalStateException().isThrownBy(() -> texts(settings("Noi SRL", null, null, APPROVED)));
    }

    private static LegalFile textOf(String version, String lines) {
        return LegalFile.parse("version: " + version + "\n# Titlu\n" + lines);
    }

    private LegalTexts texts(LegalProperties settings, Processor... used) {
        Set<Processor> processors = EnumSet.noneOf(Processor.class);
        processors.addAll(Arrays.asList(used));
        return new LegalTexts(files, settings, List.of(() -> processors, Set::of));
    }

    private static LegalProperties settings(
            @Nullable String operator, @Nullable String storage, @Nullable String backups, @Nullable String approved) {
        return new LegalProperties(
                operator,
                "RO1",
                "J12/1/2027",
                "Cluj",
                "salut@noi.test",
                "Server SA",
                "Mail SA",
                storage,
                backups,
                null,
                approved == null ? null : LocalDate.parse(approved));
    }

    private static List<String> paragraphs(LegalTexts texts, Language language) {
        return paragraphs(texts.find(LegalDocumentKind.TERMS, language));
    }

    private static List<String> paragraphs(LegalTexts texts, LegalDocumentKind kind) {
        return paragraphs(texts.find(kind, Language.RO));
    }

    private static List<String> paragraphs(LegalDocumentResponse document) {
        return document.sections().stream()
                .flatMap(section -> section.blocks().stream())
                .map(LegalBlock::text)
                .toList();
    }

    private static void assertDraft(LegalTexts texts) {
        assertThat(texts.versionToAccept()).isEmpty();
        for (LegalDocumentKind kind : LegalDocumentKind.values()) {
            assertThat(texts.find(kind, Language.EN).draft()).as(kind.name()).isTrue();
        }
    }
}
