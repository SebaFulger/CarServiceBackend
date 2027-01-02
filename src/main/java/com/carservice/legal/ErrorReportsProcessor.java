package com.carservice.legal;

import com.carservice.common.error.ErrorReportProperties;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Speaks for the reports of errors, whose package knows nothing of this one. */
@Component
class ErrorReportsProcessor implements UsedProcessors {

    private final ErrorReportProperties settings;

    ErrorReportsProcessor(ErrorReportProperties settings) {
        this.settings = settings;
    }

    @Override
    public Set<Processor> find() {
        return settings.areOn() ? Set.of(Processor.ERRORS) : Set.of();
    }
}
