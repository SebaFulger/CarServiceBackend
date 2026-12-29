package com.carservice.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.carservice.common.Language;
import com.carservice.mail.EmailTexts.Template;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class EmailTextsTest {

    private static final Pattern VALUE = Pattern.compile("\\{\\w+}(/[a-z-]+#\\{token})?");

    private final EmailTexts texts = new EmailTexts();

    @ParameterizedTest
    @EnumSource
    void saysTheSameInBothLanguages(EmailText text) {
        Template romanian = texts.find(text, Language.RO);
        Template english = texts.find(text, Language.EN);

        assertThat(valuesIn(romanian)).isEqualTo(valuesIn(english));
        assertThat(romanian.body()).isNotEqualTo(english.body());
        for (Template template : List.of(romanian, english)) {
            assertThat(template.subject()).isNotBlank().hasSizeLessThan(70).doesNotContain("\n", "{");
            assertThat(template.body()).endsWith("CarService\n");
        }
        // With a cedilla instead of a comma, which some fonts show from another one.
        assertThat(romanian.subject() + romanian.body()).doesNotContainPattern("[şţŞŢ]");
    }

    @Test
    void fillsInValuesAndKeepsEachInItsLine() {
        var template = new Template("Subject", "The shop \"{shop}\" at {site}.\n");

        assertThat(template.bodyWith(Map.of("shop", "Nord\r\n\n$1 {site}", "site", "https://nord.test")))
                .isEqualTo("The shop \"Nord $1 {site}\" at https://nord.test.\n");
    }

    @Test
    void refusesToSendATextWithAHole() {
        assertThatIllegalStateException()
                .isThrownBy(() -> new Template("Subject", "{site}#{token}").bodyWith(Map.of("site", "x")))
                .withMessageContaining("{token}");
    }

    private static List<String> valuesIn(Template template) {
        return VALUE.matcher(template.body()).results().map(MatchResult::group).toList();
    }
}
