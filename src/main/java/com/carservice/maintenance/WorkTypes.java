package com.carservice.maintenance;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import com.carservice.jobtemplate.JobTemplateSummary;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Which types of work the jobs were. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class WorkTypes {

    private final WorkTypeRepository types;

    WorkTypes(WorkTypeRepository types) {
        this.types = types;
    }

    /** By job, and by name. A job without any is not in it. */
    public Map<UUID, List<JobTemplateSummary>> of(Collection<UUID> serviceRecordIds) {
        return types.findOfJobs(serviceRecordIds).stream()
                .collect(groupingBy(TypeOfJob::serviceRecordId, mapping(TypeOfJob::type, toList())));
    }
}
