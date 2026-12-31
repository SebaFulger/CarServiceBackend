package com.carservice.maintenance;

import java.time.LocalDate;

/** What the odometer of a vehicle showed on a day. */
public record Reading(LocalDate day, int mileageKm) {}
