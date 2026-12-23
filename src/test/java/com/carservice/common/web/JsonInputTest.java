package com.carservice.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.json.JsonMapper;

class JsonInputTest {

    private enum Color {
        RED
    }

    private record Input(
            String text,
            @AsTyped String password,
            UUID id,
            LocalDate day,
            Color color,
            Integer count,
            BigDecimal amount) {}

    private final JsonMapper json = strictMapper();

    @Test
    void trimsTextButTakesAPasswordExactlyAsTyped() {
        Input input = read("""
                {"text": "  Dacia ", "password": "  doua spatii  "}""");

        assertThat(input.text()).isEqualTo("Dacia");
        assertThat(input.password()).isEqualTo("  doua spatii  ");
    }

    @Test
    void countsBlankTextAsLeftOutWhateverTheType() {
        assertThat(read("""
                {"text": " ", "id": "", "day": " ", "color": "", "count": " ", "amount": ""}""")).isEqualTo(new Input(null, null, null, null, null, null, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"text", "password"})
    void refusesTheNulCharacterInText(String field) {
        assertThatThrownBy(() -> read("{\"" + field + "\": \"a\\u0000b\"}")).isInstanceOf(StreamReadException.class);
    }

    /** What is left of an emoji when a text is cut in the middle of it. */
    @ParameterizedTest
    @ValueSource(strings = {"\\ud83d", "\\ude97", "\\ude97\\ud83d"})
    void refusesHalfOfASurrogatePair(String half) {
        assertThatThrownBy(() -> read("{\"text\": \"a" + half + "b\"}")).isInstanceOf(StreamReadException.class);
        assertThatThrownBy(() -> read("{\"password\": \"a" + half + "\"}")).isInstanceOf(StreamReadException.class);
    }

    @Test
    void acceptsAWholeSurrogatePair() {
        assertThat(read("{\"text\": \"a\\ud83d\\ude97b\"}").text()).isEqualTo("a🚗b");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"text\": 123",
                "\"text\": 1.5",
                "\"text\": true",
                "\"text\": [\"a\"]",
                "\"text\": {}",
                "\"password\": 123456789012",
                "\"id\": 1",
                "\"id\": \"AZPwoREScnKDM0RERVVmZg==\"",
                "\"day\": 20000",
                "\"day\": [2026, 12, 22]",
                "\"day\": \"2026-12-21T22:30:00Z\""
            })
    void refusesAValueOfAnotherTypeAndNamesTheField(String property) {
        String field = property.substring(1, property.indexOf('"', 1));

        assertThatThrownBy(() -> read("{" + property + "}"))
                .isInstanceOfSatisfying(
                        MismatchedInputException.class,
                        e -> assertThat(e.getPath())
                                .extracting(reference -> reference.getPropertyName())
                                .containsExactly(field));
    }

    private Input read(String body) {
        return json.readValue(body, Input.class);
    }

    private static JsonMapper strictMapper() {
        JsonMapper.Builder builder = JsonMapper.builder();
        new JsonConfig().strictInput().customize(builder);
        return builder.build();
    }
}
