package com.carservice.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.MailServer.Mail;
import java.time.Duration;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Opens the emails that the API sends. Each is read once, so that a test never gets the link of an earlier one. */
public final class Mailbox {

    private static final Pattern LINK = Pattern.compile("(https?://\\S+)#(\\S+)");

    private final MailServer server;
    private final Runnable delivery;
    /** By identity, because two emails can say the same. */
    private final Set<Mail> opened = Collections.newSetFromMap(new IdentityHashMap<>());

    /** @param delivery sends what is waiting, or does nothing if the API does so by itself */
    Mailbox(MailServer server, Runnable delivery) {
        this.server = server;
        this.delivery = delivery;
    }

    public Mail next(String recipient) {
        await().atMost(Duration.ofSeconds(10)).until(() -> !unopened(recipient).isEmpty());
        Mail mail = unopened(recipient).getFirst();
        opened.add(mail);
        return mail;
    }

    /** The token in the link of the next email. */
    public String nextToken(String recipient) {
        Matcher link = LINK.matcher(next(recipient).text());
        assertThat(link.find()).as("an email with a link").isTrue();
        return link.group(2);
    }

    /** Delivers everything first, so that nothing can still be on its way. */
    public List<Mail> unopened(String recipient) {
        delivery.run();
        return server.received().stream()
                .filter(mail -> mail.recipient().equals(recipient) && !opened.contains(mail))
                .toList();
    }
}
