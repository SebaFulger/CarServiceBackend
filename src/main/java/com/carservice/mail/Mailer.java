package com.carservice.mail;

import com.carservice.common.Delivery;
import com.carservice.common.text.Placeholders;
import jakarta.mail.internet.InternetAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Hands an email to the mail server. Text only, so that a shop's name cannot bring markup along. */
@Component
public class Mailer {

    private static final Logger log = LoggerFactory.getLogger(Mailer.class);

    private final JavaMailSender server;
    private final EmailTexts texts;
    private final MailProperties settings;
    private final SiteProperties site;

    Mailer(JavaMailSender server, EmailTexts texts, MailProperties settings, SiteProperties site) {
        this.server = server;
        this.texts = texts;
        this.settings = settings;
        this.site = site;
    }

    void send(String recipient, Email email) {
        Map<String, String> values = new HashMap<>(email.values());
        values.put("site", site.url());
        values.put("support", settings.support());
        EmailTexts.Template text = texts.find(email.text(), email.language());
        server.send(message -> {
            var mail = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            mail.setFrom(settings.from());
            mail.setTo(recipient);
            mail.setSubject(text.subject());
            mail.setText(Placeholders.fill(text.body(), values));
        });
    }

    /** Says what is known afterwards, because a customer must not get the same message twice. */
    public Delivery send(CustomerEmail email) {
        try {
            server.send(message -> {
                var mail = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
                String from = email.from().isBlank() ? settings.from() : email.from();
                if (email.senderName() == null) {
                    mail.setFrom(from);
                } else {
                    mail.setFrom(new InternetAddress(from).getAddress(), email.senderName());
                }
                mail.setTo(email.recipient());
                if (email.answersTo() != null) {
                    mail.setReplyTo(email.answersTo());
                }
                mail.setSubject(email.subject());
                mail.setText(email.text());
            });
            return Delivery.ACCEPTED;
        } catch (MailException e) {
            log.warn("The mail server did not take a message to a customer: {}", MailServerAnswer.nameOf(e));
            return MailServerAnswer.to(e);
        }
    }
}
