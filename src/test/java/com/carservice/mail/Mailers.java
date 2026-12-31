package com.carservice.mail;

import org.springframework.mail.javamail.JavaMailSenderImpl;

/** Makes a {@link Mailer} for a server that a test has set up, and that is not waited for as long as a real one. */
public final class Mailers {

    private static final String SHORT = "500";

    private Mailers() {}

    public static Mailer to(int port) {
        var server = new JavaMailSenderImpl();
        server.setHost("localhost");
        server.setPort(port);
        for (String limit : new String[] {"connectiontimeout", "timeout", "writetimeout"}) {
            server.getJavaMailProperties().setProperty("mail.smtp." + limit, SHORT);
        }
        return new Mailer(
                server,
                new EmailTexts(),
                new MailProperties("CarService <no-reply@carservice.test>", "ajutor@carservice.test", 3),
                new SiteProperties("https://carservice.test"));
    }
}
