package com.carservice.message;

import com.carservice.appointment.NoticeKind;

/** What a customer is told. */
public enum MessageKind {
    INSPECTION(NoticeKind.INSPECTION),
    INSURANCE(NoticeKind.INSURANCE),
    ROAD_TAX(NoticeKind.ROAD_TAX),
    MAINTENANCE(NoticeKind.MAINTENANCE),
    /** That one was confirmed, moved or cancelled. Which of them is decided when it leaves. */
    APPOINTMENT(NoticeKind.APPOINTMENT),
    /** The day before. */
    APPOINTMENT_REMINDER(NoticeKind.APPOINTMENT);

    private final NoticeKind setting;

    MessageKind(NoticeKind setting) {
        this.setting = setting;
    }

    /** Of something that is due. */
    static MessageKind about(NoticeKind due) {
        return valueOf(due.name());
    }

    /** What an owner switches on to have it sent. */
    NoticeKind setting() {
        return setting;
    }

    boolean isAboutAppointment() {
        return setting == NoticeKind.APPOINTMENT;
    }
}
