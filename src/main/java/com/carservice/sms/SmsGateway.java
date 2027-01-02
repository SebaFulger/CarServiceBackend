package com.carservice.sms;

import com.carservice.common.Delivery;
import java.util.UUID;

/** Sends text to a phone. There is one only if a provider is set, and without it everything else works (ADR 0025). */
public interface SmsGateway {

    /**
     * Outside of any transaction, and never again for the same id unless the answer was {@link Delivery#REFUSED_FOR_NOW}.
     *
     * @param number from {@link MobileNumber}
     * @param text from {@link SmsText}
     */
    Delivery send(UUID id, String number, String text);
}
