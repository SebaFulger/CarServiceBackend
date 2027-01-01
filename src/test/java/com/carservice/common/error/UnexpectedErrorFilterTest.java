package com.carservice.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import jakarta.servlet.FilterChain;
import java.io.EOFException;
import java.io.IOException;
import org.apache.coyote.CloseNowException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class UnexpectedErrorFilterTest {

    private final UnexpectedErrorFilter filter = new UnexpectedErrorFilter(new ApiErrorWriter(new JsonMapper()));
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test
    void answersWithTheCommonBodyAndNothingOfWhatWasWrittenBefore(CapturedOutput log) throws Exception {
        send((request, answer) -> {
            answer.getOutputStream().write("half".getBytes());
            throw new IllegalStateException();
        });

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).startsWith("{").contains("INTERNAL_ERROR");
        assertThat(log).containsOnlyOnce("Unexpected error");
    }

    /** An ordinary end would make half of a file look like all of it. */
    @Test
    void closesTheConnectionOnceAPartOfTheAnswerIsOut(CapturedOutput log) {
        assertCutOffAfter(new IllegalStateException());

        assertThat(log).containsOnlyOnce("Unexpected error");
    }

    @Test
    void doesNotCallAClientThatIsGoneAnError(CapturedOutput log) {
        assertCutOffAfter(new EOFException());

        assertThat(log).doesNotContain("Unexpected error");
    }

    private void assertCutOffAfter(Exception failure) {
        assertThatExceptionOfType(CloseNowException.class)
                .isThrownBy(() -> send((request, answer) -> {
                    answer.getOutputStream().write("half".getBytes());
                    answer.flushBuffer();
                    throwIt(failure);
                }));
        assertThat(response.getContentAsByteArray()).hasSize(4);
    }

    private static void throwIt(Exception failure) throws IOException {
        if (failure instanceof IOException e) {
            throw e;
        }
        throw (RuntimeException) failure;
    }

    private void send(FilterChain chain) throws Exception {
        filter.doFilter(new MockHttpServletRequest(), response, chain);
    }
}
