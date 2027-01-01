package com.carservice.servicerecord;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import com.carservice.jobtemplate.JobTemplateSummary;
import com.carservice.maintenance.WorkTypes;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The lines of several jobs in one query. The caller has one view of the database for jobs and lines, or a total could be
 * from before a change and its lines from after it.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class WorkLines {

    private final WorkLineRepository lines;
    private final WorkTypes types;

    WorkLines(WorkLineRepository lines, WorkTypes types) {
        this.lines = lines;
        this.types = types;
    }

    /** By job. One without lines is not in it. */
    public Map<UUID, List<WorkLineResponse>> of(Collection<UUID> serviceRecordIds) {
        return lines.findOfRecords(serviceRecordIds).stream()
                .collect(groupingBy(LineOfRecord::serviceRecordId, mapping(LineOfRecord::line, toList())));
    }

    /** In the same order, with the types of each job as well. */
    public List<ServiceRecordResponse> addTo(List<ServiceRecordItem> records) {
        List<UUID> ids = records.stream().map(ServiceRecordItem::id).toList();
        Map<UUID, List<WorkLineResponse>> linesOf = of(ids);
        Map<UUID, List<JobTemplateSummary>> typesOf = types.of(ids);
        return records.stream()
                .map(record -> ServiceRecordResponse.from(
                        record,
                        linesOf.getOrDefault(record.id(), List.of()),
                        typesOf.getOrDefault(record.id(), List.of())))
                .toList();
    }
}
