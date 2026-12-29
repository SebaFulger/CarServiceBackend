package com.carservice.mail;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Hands an email to the mail server. Text only, so that a shop's name cannot bring markup along. */
@Component
class Mailer {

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
            mail.setText(text.bodyWith(values));
        });
    }
}
