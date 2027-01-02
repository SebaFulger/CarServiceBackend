package com.carservice.report;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * @param thisMonth null for a mechanic, as is the next
 * @param lastMonth its same days
 */
record TodayResponse(
        LocalDate day,
        int vehiclesToCall,
        @Nullable JobsAndTotal thisMonth,
        @Nullable JobsAndTotal lastMonth) {}
