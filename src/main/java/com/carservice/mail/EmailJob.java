package com.carservice.mail;

import com.carservice.common.Delivery;
import com.carservice.tenancy.TenantScope;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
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
            Email email = write(due).orElse(null);
            if (email == null) {
                queue.close(due.id());
            } else {
                mailer.send(due.recipient(), email);
                queue.closeSent(due.id());
            }
        } catch (MailException e) {
            // Not the exception itself: its message quotes the recipient.
            log.warn("Email {} could not be sent: {}", due.id(), MailServerAnswer.nameOf(e));
            settle(due, e);
        } catch (RuntimeException e) {
            log.error("Email {} could not be written", due.id(), e);
            giveUpAfterTheLastAttempt(due);
        }
    }

    private void settle(QueuedEmail due, MailException failure) {
        if (MailServerAnswer.to(failure) == Delivery.REFUSED_FOR_GOOD) {
            // Closed and not deleted, because it still counts towards the limits.
            queue.close(due.id());
            return;
        }
        if (MailServerAnswer.isAboutTheAddress(failure)) {
            queue.noteRefusedAddress(due.id());
        }
        giveUpAfterTheLastAttempt(due);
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
}
