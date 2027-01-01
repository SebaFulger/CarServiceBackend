package com.carservice.message;

import com.carservice.appointment.NoticeKind;
import com.carservice.customer.ContactChannel;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record VehicleOutlookResponse(List<Item> items) {

    /**
     * @param jobTemplateId null for a paper
     * @param told null if they have heard nothing of it
     * @param next the first message that is not written down yet, or null if none follows
     */
    record Item(
            NoticeKind kind,
            @Nullable UUID jobTemplateId,
            @Nullable ToldResponse told,
            @Nullable NextReminder next) {}

    /** @param day on the calendar of the shop */
    record NextReminder(LocalDate day, ContactChannel channel) {}
}
