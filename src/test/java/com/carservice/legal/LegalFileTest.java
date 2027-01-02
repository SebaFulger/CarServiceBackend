package com.carservice.legal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LegalFileTest {

    private static final String START = "version: 2027-02-01\n# Termeni\n";

    @Test
    void readsHeadingsParagraphsListsAndTables() {
        LegalFile file = LegalFile.parse(START + """

                La început.
                Încă un rând.

                ## Cine
                - Unu
                - Doi
                După listă.

                ### Mai jos

                | Cine | Ce |
                |---|---|
                | Ana | Trimite: a, b |
                | Dan | Ține |
                ## Gol
                """);

        assertThat(file.version()).isEqualTo(LocalDate.of(2027, 2, 1));
        assertThat(file.title()).isEqualTo("Termeni");
        assertThat(file.sections(processor -> true))
                .containsExactly(
                        new LegalSection(
                                null,
                                List.of(LegalBlock.paragraph("La început."), LegalBlock.paragraph("Încă un rând."))),
                        new LegalSection(
                                "Cine",
                                List.of(LegalBlock.list(List.of("Unu", "Doi")), LegalBlock.paragraph("După listă."))),
                        new LegalSection(
                                "Mai jos",
                                List.of(LegalBlock.table(
                                        List.of("Cine", "Ce"),
                                        List.of(List.of("Ana", "Trimite: a, b"), List.of("Dan", "Ține"))))),
                        new LegalSection("Gol", List.of()));
    }

    /** They belong to what stands above them, as if there were no condition. */
    @Test
    void leavesOutWhatThisServerDoesNotNeed() {
        LegalFile file = LegalFile.parse(START + """
                | Cine |
                |---|
                | Noi |
                ?sms | SMSAPI |
                ?apple | Apple |

                - Una
                ?backups - Alta

                ?google Trece prin Google.
                """);

        assertThat(file.sections(Processor.SMS::equals))
                .containsExactly(new LegalSection(
                        null,
                        List.of(
                                LegalBlock.table(List.of("Cine"), List.of(List.of("Noi"), List.of("SMSAPI"))),
                                LegalBlock.list(List.of("Una")))));
        assertThat(file.sections(processor -> processor != Processor.SMS))
                .containsExactly(new LegalSection(
                        null,
                        List.of(
                                LegalBlock.table(List.of("Cine"), List.of(List.of("Noi"), List.of("Apple"))),
                                LegalBlock.list(List.of("Una", "Alta")),
                                LegalBlock.paragraph("Trece prin Google."))));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "#### Prea adânc",
                "##Fără spațiu",
                "# Încă un titlu",
                "* Altă listă",
                "1. Numerotat",
                "  - Mai adânc",
                "-Fără spațiu",
                "Ceva **important**",
                "O [legătură](https://a.test)",
                "Un <b>semn</b>",
                "> Citat",
                "?fax Trece prin fax.",
                "? sms Cu spațiu.",
                "| Fără capăt |",
                "| Cine |\n| Ana |",
                "| Cine | Ce |\n|---|---|\n| Ana |",
                "| Cine | Ce |\n|---|\n| Ana | Da |",
                "| Cine |\n|---|\n| Ana",
                "- ## Titlu în listă"
            })
    void refusesWhatThePageCouldNotShow(String line) {
        assertThatIllegalStateException().isThrownBy(() -> LegalFile.parse(START + line));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"# Termeni", "version: 1\n# Termeni", "version: 2027-02-01\nTermeni", "version: 2027-02-01", "\n"
            })
    void beginsWithVersionAndTitle(String start) {
        assertThatIllegalStateException().isThrownBy(() -> LegalFile.parse(start));
    }

    @Test
    void knowsThatALawyerStillHasToAnswer() {
        assertThat(LegalFile.parse(START + "Gata.").hasOpenQuestions()).isFalse();
        assertThat(LegalFile.parse(START + "- Cam [De verificat: cât?]").hasOpenQuestions())
                .isTrue();
    }
}
