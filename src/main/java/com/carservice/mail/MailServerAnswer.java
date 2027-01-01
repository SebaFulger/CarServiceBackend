package com.carservice.mail;

import com.carservice.common.Delivery;
import jakarta.mail.MessagingException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException;
import org.eclipse.angus.mail.util.MailConnectException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;

/** Reads a failure of the mail library. */
final class MailServerAnswer {

    /** An answer with "no" in it. There is no code if the server went away in the middle. */
    private static final int LOWEST_REFUSAL = 400;

    private static final int LOWEST_REFUSAL_FOR_GOOD = 500;

    /** The server has something against us and not against the address, such as our network on a blocklist (RFC 3463). */
    private static final Pattern POLICY = Pattern.compile("\\b5\\.7\\.\\d");

    private MailServerAnswer() {}

    /** Whatever is not a clear no counts as no answer. */
    static Delivery to(MailException failure) {
        if (failure instanceof MailParseException || failure instanceof MailPreparationException) {
            return Delivery.REFUSED_FOR_GOOD;
        }
        if (failure instanceof MailAuthenticationException) {
            return Delivery.REFUSED_FOR_NOW;
        }
        List<Exception> reasons = reasonsOf(failure);
        for (Exception reason : reasons) {
            if (reason instanceof SMTPAddressFailedException address && address.getReturnCode() >= LOWEST_REFUSAL) {
                boolean forGood = address.getReturnCode() >= LOWEST_REFUSAL_FOR_GOOD
                        && !POLICY.matcher(String.valueOf(address.getMessage())).find();
                return forGood ? Delivery.REFUSED_FOR_GOOD : Delivery.REFUSED_FOR_NOW;
            }
        }
        return reasons.stream().anyMatch(MailServerAnswer::isRefusal) ? Delivery.REFUSED_FOR_NOW : Delivery.NO_ANSWER;
    }

    /** Never the exception itself in a log: its message quotes the recipient. */
    static String nameOf(MailException failure) {
        List<Exception> reasons = reasonsOf(failure);
        Throwable reason = reasons.isEmpty() ? NestedExceptionUtils.getMostSpecificCause(failure) : reasons.getFirst();
        return reason.getClass().getSimpleName();
    }

    private static boolean isRefusal(Exception reason) {
        return switch (reason) {
            case MailConnectException nobodyThere -> true;
            case SMTPSendFailedException answer -> answer.getReturnCode() >= LOWEST_REFUSAL;
            case SMTPSenderFailedException answer -> answer.getReturnCode() >= LOWEST_REFUSAL;
            default -> false;
        };
    }

    private static List<Exception> reasonsOf(MailException failure) {
        List<Exception> reasons = new ArrayList<>();
        if (failure instanceof MailSendException sending) {
            for (Exception reason : sending.getMessageExceptions()) {
                while (reason != null) {
                    reasons.add(reason);
                    reason = reason instanceof MessagingException chained ? chained.getNextException() : null;
                }
            }
        }
        return reasons;
    }
}
