package com.carservice.message;

import com.carservice.customer.ContactChannel;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;

/**
 * How a customer can be written to. Which way a message goes is decided here and nowhere else, also for whoever only asks
 * (ADR 0025).
 *
 * @param agrees to SMS or to email
 * @param email that they have agreed to be written to, also if it was refused before. Null if there is none
 * @param phone the same for SMS, as somebody has typed it. Null as well if this server sends none
 * @param addresses all of theirs, as a message would have them as its recipient. Whoever has one of them has had these
 * @param mobile the number of that phone, or null if it cannot get an SMS or was refused before
 */
record Reach(
        boolean agrees,
        boolean prefersSms,
        @Nullable String email,
        boolean emailRefused,
        @Nullable String phone,
        @Nullable String mobile,
        List<String> addresses) {

    /** Whether to plan for them at all. A phone that gets no SMS brings a message that says so. */
    boolean isWorthTrying() {
        return hasEmail() || phone != null;
    }

    /**
     * Never both ways, and never an SMS after an email that was refused for now: it would cost money because of trouble that
     * passes.
     *
     * @param triedBefore whether a provider has refused this very message for now
     * @param roomForSms whether the limits leave room for it. Only asked if it matters
     */
    Way choose(boolean triedBefore, BooleanSupplier roomForSms) {
        if (!agrees) {
            return new Way(ContactChannel.EMAIL, MessageReason.STOPPED);
        }
        if (hasEmail() && (mobile == null || !prefersSms || triedBefore)) {
            return Way.open(ContactChannel.EMAIL);
        }
        if (mobile != null) {
            if (roomForSms.getAsBoolean()) {
                return Way.open(ContactChannel.SMS);
            }
            return hasEmail() ? Way.open(ContactChannel.EMAIL) : new Way(ContactChannel.SMS, MessageReason.SHOP_LIMIT);
        }
        if (email == null && phone == null) {
            return new Way(ContactChannel.EMAIL, MessageReason.CHANGED);
        }
        boolean byPhone = phone != null && (prefersSms || email == null);
        return new Way(byPhone ? ContactChannel.SMS : ContactChannel.EMAIL, MessageReason.ADDRESS_REFUSED);
    }

    /** What to show while a message waits. The limits are only known when it leaves. */
    ContactChannel expected(boolean triedBefore) {
        return choose(triedBefore, () -> true).channel();
    }

    /** As it is on the customer. */
    @Nullable
    String typed(ContactChannel channel) {
        return channel == ContactChannel.SMS ? phone : email;
    }

    private boolean hasEmail() {
        return email != null && !emailRefused;
    }
}
