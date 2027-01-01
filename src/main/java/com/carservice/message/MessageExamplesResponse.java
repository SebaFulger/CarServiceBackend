package com.carservice.message;

import com.carservice.appointment.NoticeKind;
import java.util.List;

/** @param senderName who an email is from */
record MessageExamplesResponse(String senderName, List<Example> items) {

    /**
     * @param subject of the email, which is the sentence of this message
     * @param email its whole text
     * @param sms the whole SMS
     */
    record Example(NoticeKind notice, String subject, String email, String sms) {}
}
