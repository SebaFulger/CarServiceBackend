package com.carservice.mail;

import com.carservice.common.Delivery;
import jakarta.mail.MessagingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

    /** It is closing down, or wants a sign-in first. Both would be said to any other email as well. */
    private static final Set<Integer> TROUBLE_OF_THE_SERVER = Set.of(421, 530);

    private static final int NO_CODE = -1;

    /**
     * That there is no such mailbox, or that it takes nothing (RFC 3463). Everything else, and an answer without such a code, can
     * be about us: a sender that the server does not know, no sign-in, a quota, a blocklist. Then a wrong setting of ours would
     * throw away every email. Only at the beginning, because the rest can quote the address.
     */
    private static final Pattern NO_SUCH_MAILBOX = Pattern.compile("^5\\d\\d[ -]5\\.(1\\.([1-6]|10)|2\\.[12])(?!\\d)");

    private MailServerAnswer() {}

    /** Whatever is not a clear no counts as no answer. */
    static Delivery to(MailException failure) {
        boolean nobodyWasAsked = failure instanceof MailParseException || failure instanceof MailPreparationException;
        if (nobodyWasAsked || failure instanceof MailAuthenticationException) {
            return Delivery.REFUSED_FOR_NOW;
        }
        Exception refusal = refusalOfTheAddress(failure).orElse(null);
        if (refusal != null) {
            boolean forGood = NO_SUCH_MAILBOX
                    .matcher(String.valueOf(refusal.getMessage()))
                    .find();
            return forGood ? Delivery.REFUSED_FOR_GOOD : Delivery.REFUSED_FOR_NOW;
        }
        return reasonsOf(failure).stream().anyMatch(MailServerAnswer::isRefusal)
                ? Delivery.REFUSED_FOR_NOW
                : Delivery.NO_ANSWER;
    }

    /**
     * Whether the server works and has said no to this one, because of its recipient, its sender or its text. Some take every
     * recipient, and something behind them decides once they have the text.
     */
    static boolean isAboutThisEmail(MailException failure) {
        List<Integer> refusals = reasonsOf(failure).stream()
                .map(MailServerAnswer::codeOf)
                .filter(code -> code >= LOWEST_REFUSAL)
                .toList();
        return !refusals.isEmpty() && refusals.stream().noneMatch(TROUBLE_OF_THE_SERVER::contains);
    }

    private static Optional<Exception> refusalOfTheAddress(MailException failure) {
        return reasonsOf(failure).stream()
                .filter(reason -> reason instanceof SMTPAddressFailedException && codeOf(reason) >= LOWEST_REFUSAL)
                .findFirst();
    }

    /** Never the exception itself in a log: its message quotes the recipient. With the code of the answer, if there was one. */
    static String nameOf(MailException failure) {
        List<Exception> reasons = reasonsOf(failure);
        Throwable reason = reasons.isEmpty() ? NestedExceptionUtils.getMostSpecificCause(failure) : reasons.getFirst();
        String code = reasons.stream()
                .map(MailServerAnswer::codeOf)
                .filter(found -> found >= LOWEST_REFUSAL)
                .findFirst()
                .map(found -> " " + found)
                .orElse("");
        return reason.getClass().getSimpleName() + code;
    }

    private static boolean isRefusal(Exception reason) {
        return reason instanceof MailConnectException || codeOf(reason) >= LOWEST_REFUSAL;
    }

    private static int codeOf(Exception reason) {
        return switch (reason) {
            case SMTPAddressFailedException answer -> answer.getReturnCode();
            case SMTPSenderFailedException answer -> answer.getReturnCode();
            case SMTPSendFailedException answer -> answer.getReturnCode();
            default -> NO_CODE;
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
