package com.carservice.mail;

import com.carservice.tenancy.TenantScope;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends what is in the queue. An email can arrive twice, if the API stops between sending it and noting it. */
@Component
class EmailJob {

    private static final Logger log = LoggerFactory.getLogger(EmailJob.class);

    private final EmailQueue queue;
    private final Map<EmailKind, EmailAuthor> authors;
    private final Mailer mailer;

    EmailJob(EmailQueue queue, List<EmailAuthor> authors, Mailer mailer) {
        this.queue = queue;
        this.authors = authors.stream().collect(Collectors.toMap(EmailAuthor::kind, Function.identity()));
        this.mailer = mailer;
        if (!this.authors.keySet().containsAll(Arrays.asList(EmailKind.values()))) {
            throw new IllegalStateException("A kind of email has no author, only " + this.authors.keySet());
        }
    }

    @Scheduled(cron = "${app.mail.send-cron}")
    void sendDue() {
        queue.takeDue().forEach(this::send);
    }

    @Scheduled(cron = "${app.mail.cleanup-cron}")
    void deleteClosed() {
        queue.deleteClosed();
    }

    private void send(QueuedEmail due) {
        try {
            write(due).ifPresent(email -> mailer.send(due.recipient(), email));
            queue.close(due.id());
        } catch (MailException e) {
            // Not the exception itself: its message quotes the recipient.
            log.warn("Email {} could not be sent: {}", due.id(), reasonOf(e));
            giveUpAfterTheLastAttempt(due);
        } catch (RuntimeException e) {
            log.error("Email {} could not be written", due.id(), e);
            giveUpAfterTheLastAttempt(due);
        }
    }

    private Optional<Email> write(QueuedEmail due) {
        EmailAuthor author = authors.get(due.kind());
        return due.shopId() == null ? author.write(due) : TenantScope.inShop(due.shopId(), () -> author.write(due));
    }

    private void giveUpAfterTheLastAttempt(QueuedEmail due) {
        if (due.lastAttempt()) {
            queue.giveUp(due.id());
            log.error("Gave up email {} of kind {}", due.id(), due.kind());
        }
    }

    private static String reasonOf(MailException e) {
        Exception[] refusals =
                e instanceof MailSendException sending ? sending.getMessageExceptions() : new Exception[0];
        Throwable reason = refusals.length > 0 ? refusals[0] : NestedExceptionUtils.getMostSpecificCause(e);
        return reason.getClass().getSimpleName();
    }
}
