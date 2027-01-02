package com.carservice.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Delivery;
import com.carservice.support.MailServer;
import jakarta.mail.Address;
import jakarta.mail.internet.InternetAddress;
import java.util.Map;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;

/** An address that is refused for good gets nothing any more, so nothing else may look like one. */
class MailServerAnswerTest {

    private static final Address[] NOBODY = {};

    private final MailServer server = new MailServer();

    @AfterEach
    void stopTheServer() {
        server.close();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "550 5.1.1 <ana@nord.test> unknown",
                "550-5.1.1 The email account that you tried to reach does not exist.\r\n550 5.1.1 Check it",
                "553 5.1.3 not an address",
                "556 5.1.10 the domain takes no mail",
                "550 5.2.1 the mailbox is disabled"
            })
    void knowsAnAddressThatTakesNothing(String answer) {
        assertThat(answerTo("ana@nord.test", answer)).isEqualTo(Delivery.REFUSED_FOR_GOOD);
    }

    /** Many servers look at the sender and the sign-in only once they know the recipient. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "554 5.7.1 <ana@nord.test>: Relay access denied",
                "550 relay not permitted",
                "550 5.7.60 Client does not have permissions to send as this sender",
                "553 5.7.1 <no-reply@carservice.test>: Sender address rejected: not owned by user",
                "550 5.1.8 <no-reply@carservice.test>: Sender address rejected: Domain not found",
                "550 5.1.7 <no-reply@carservice.test>: Sender address rejected",
                "530 Authentication required",
                "530 5.7.0 Must issue a STARTTLS command first",
                "550 5.4.5 Daily sending quota exceeded",
                "550 5.1.19 something that nobody knows",
                "450 4.2.0 greylisted",
                "450 4.1.1 not for now"
            })
    void takesNoTroubleOfOursForOneOfTheAddress(String answer) {
        assertThat(answerTo("ana@nord.test", answer)).isEqualTo(Delivery.REFUSED_FOR_NOW);
    }

    /** Or somebody could choose an address that says what they want. */
    @Test
    void looksOnlyAtTheCodeAndNotAtTheAddress() {
        String typed = "550-5.1.1@nord.test";

        assertThat(answerTo(typed, "554 5.7.1 <" + typed + ">: Relay access denied"))
                .isEqualTo(Delivery.REFUSED_FOR_NOW);
        assertThat(answerTo("5.7.1@nord.test", "550 5.1.1 <5.7.1@nord.test> unknown"))
                .isEqualTo(Delivery.REFUSED_FOR_GOOD);
    }

    @Test
    void takesAWrongSettingForNoAnswerAboutTheAddress() throws Exception {
        var us = new InternetAddress("no-reply@carservice.test");

        assertThat(MailServerAnswer.to(new MailAuthenticationException("535 5.7.8 wrong password")))
                .isEqualTo(Delivery.REFUSED_FOR_NOW);
        assertThat(MailServerAnswer.to(failure(new SMTPSenderFailedException(us, "MAIL FROM", 550, "550 5.1.1 no"))))
                .isEqualTo(Delivery.REFUSED_FOR_NOW);
        assertThat(MailServerAnswer.to(failure(
                        new SMTPSendFailedException("DATA", 550, "550 5.1.1 no", null, NOBODY, NOBODY, NOBODY))))
                .isEqualTo(Delivery.REFUSED_FOR_NOW);
        assertThat(MailServerAnswer.isAboutTheAddress(
                        failure(new SMTPSenderFailedException(us, "MAIL", 550, "550 no"))))
                .isFalse();
        assertThat(MailServerAnswer.isAboutTheAddress(
                        failure(new SMTPAddressFailedException(us, "RCPT", 450, "450 no"))))
                .isTrue();
        // The server went away while it was asked.
        assertThat(MailServerAnswer.isAboutTheAddress(failure(new SMTPAddressFailedException(us, "RCPT", -1, "[EOF]"))))
                .isFalse();
        assertThat(send("ana@nord.test", "CarService no-reply@carservice.test")).isEqualTo(Delivery.REFUSED_FOR_NOW);
        assertThat(server.received()).isEmpty();
    }

    private static MailSendException failure(Exception reason) {
        return new MailSendException(Map.of("email", reason));
    }

    private Delivery answerTo(String recipient, String answer) {
        server.refuse(recipient, answer);
        return send(recipient, "");
    }

    private Delivery send(String recipient, String from) {
        return Mailers.to(server.port()).send(new CustomerEmail(recipient, from, "Nord", null, "Subiect", "Text"));
    }
}
