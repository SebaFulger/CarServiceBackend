package com.carservice.appointment;

import com.carservice.user.MechanicSummary;
import java.util.List;

/**
 * @param complete false if a limit left something out
 * @param mechanics who can be booked now, by name
 */
record CalendarResponse(
        boolean complete,
        List<AppointmentResponse> appointments,
        List<TimeOffResponse> timeOff,
        List<MechanicSummary> mechanics) {}
