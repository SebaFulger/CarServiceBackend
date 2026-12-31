package com.carservice.report;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * @param openJobs for a mechanic only their own
 * @param thisMonth null for a mechanic, as is the next
 * @param lastMonth its same days
 */
record TodayResponse(
        LocalDate day,
        OpenJobs openJobs,
        int vehiclesToCall,
        @Nullable JobsAndTotal thisMonth,
        @Nullable JobsAndTotal lastMonth) {}
