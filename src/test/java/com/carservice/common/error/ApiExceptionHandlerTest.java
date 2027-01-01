package com.carservice.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;

@ExtendWith(OutputCaptureExtension.class)
class ApiExceptionHandlerTest {

    private static final IOException BROKEN_PIPE = new IOException("Broken pipe");

    private final ApiExceptionHandler handler = new ApiExceptionHandler();
    private final WebRequest request = new ServletWebRequest(new MockHttpServletRequest());

    @Test
    void doesNotCountAClientThatHangsUpDuringTheAnswerAsAnError(CapturedOutput log) throws Exception {
        var hungUp = new HttpMessageNotWritableException("Not written", new ClientAbortException(BROKEN_PIPE));

        assertThat(handler.handleException(hungUp, request)).isNull();

        assertThat(log).doesNotContain("Unexpected error");
    }

    @Test
    void logsAnAnswerThatCannotBeWrittenForAnotherReason(CapturedOutput log) throws Exception {
        var mistake = new HttpMessageNotWritableException("Not written", new IllegalStateException());

        assertThat(handler.handleException(mistake, request).getStatusCode().value())
                .isEqualTo(500);

        assertThat(log).containsOnlyOnce("Unexpected error");
    }

    /** The driver reports it in the same words as a client that hangs up. */
    @Test
    void logsALostDatabaseConnection(CapturedOutput log) {
        var lost = new DataAccessResourceFailureException("No connection", BROKEN_PIPE);

        assertThat(handler.handleUnexpected(lost, request).getStatusCode().value())
                .isEqualTo(500);

        assertThat(log).containsOnlyOnce("Unexpected error");
    }
}
