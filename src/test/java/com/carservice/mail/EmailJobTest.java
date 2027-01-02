package com.carservice.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;

@ExtendWith(OutputCaptureExtension.class)
class EmailJobTest {

    private static final Email EMAIL = new Email(EmailText.RESET_PASSWORD, Language.RO, Map.of());

    private static final OffsetDateTime ASKED = OffsetDateTime.parse("2026-12-30T12:00:00Z");

    private final EmailQueue queue = mock();
    private final Mailer mailer = mock();
    private Optional<Email> written = Optional.of(EMAIL);
    private final EmailJob job = new EmailJob(
            queue, Arrays.stream(EmailKind.values()).map(this::author).toList(), mailer);

    @Test
    void closesAnEmailOnceItIsSent() {
        QueuedEmail due = due("ana@nord.test", false);

        job.sendDue();

        verify(mailer).send("ana@nord.test", EMAIL);
        verify(queue).closeSent(due.id());
    }

    @Test
    void closesWhatHasNothingToSay() {
        QueuedEmail due = due("ana@nord.test", false);
        written = Optional.empty();

        job.sendDue();

        verify(mailer, never()).send(any(), any());
        verify(queue).close(due.id());
        verify(queue, never()).closeSent(any());
    }

    @Test
    void goesOnWithTheNextAndNamesOnlyTheIdOfTheOneThatFailed(CapturedOutput log) {
        var refused =
                new QueuedEmail(UUID.randomUUID(), EmailKind.PASSWORD_RESET, "ana@nord.test", null, null, ASKED, false);
        var next =
                new QueuedEmail(UUID.randomUUID(), EmailKind.PASSWORD_RESET, "dan@nord.test", null, null, ASKED, false);
        when(queue.takeDue()).thenReturn(List.of(refused, next));
        doThrow(new MailSendException("550 <ana@nord.test> unknown"))
                .when(mailer)
                .send("ana@nord.test", EMAIL);
        doNothing().when(mailer).send("dan@nord.test", EMAIL);

        job.sendDue();

        verify(queue, never()).closeSent(refused.id());
        verify(queue, never()).close(refused.id());
        verify(queue, never()).giveUp(any());
        verify(queue).closeSent(next.id());
        assertThat(log).contains(refused.id().toString(), "MailSendException").doesNotContain("ana@nord.test");
    }

    @Test
    void givesUpAfterTheLastAttempt(CapturedOutput log) {
        QueuedEmail due = due("ana@nord.test", true);
        doThrow(new MailSendException("no answer")).when(mailer).send(any(), any());

        job.sendDue();

        verify(queue).giveUp(due.id());
        assertThat(log).contains("Gave up email " + due.id());
    }

    @Test
    void refusesToStartIfNobodyWritesAKindOfEmail() {
        assertThatIllegalStateException()
                .isThrownBy(() -> new EmailJob(queue, List.of(author(EmailKind.INVITATION)), mailer));
    }

    private QueuedEmail due(String recipient, boolean lastAttempt) {
        var due =
                new QueuedEmail(UUID.randomUUID(), EmailKind.PASSWORD_RESET, recipient, null, null, ASKED, lastAttempt);
        when(queue.takeDue()).thenReturn(List.of(due));
        return due;
    }

    private EmailAuthor author(EmailKind kind) {
        return new EmailAuthor() {
            @Override
            public EmailKind kind() {
                return kind;
            }

            @Override
            public Optional<Email> write(QueuedEmail due) {
                return written;
            }
        };
    }
}
