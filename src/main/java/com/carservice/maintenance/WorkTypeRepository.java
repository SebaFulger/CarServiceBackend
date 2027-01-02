package com.carservice.maintenance;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface WorkTypeRepository extends Repository<WorkType, UUID> {

    /**
     * That {@code w} was done, and nothing of its type on its vehicle after it. Of work on the same day, the job that was
     * entered last counts as later, and any job as later than work of another shop.
     */
    String IS_LAST = """
            w.doneOn is not null and not exists (
                select 1 from WorkType later
                where later.vehicleId = w.vehicleId and later.jobTemplateId = w.jobTemplateId
                  and (later.doneOn > w.doneOn or later.doneOn = w.doneOn
                       and (later.serviceRecordId > w.serviceRecordId
                            or w.serviceRecordId is null and later.serviceRecordId is not null)))""";

    WorkType save(WorkType type);

    void delete(WorkType type);

    List<WorkType> findByServiceRecordId(UUID serviceRecordId);

    /** What another shop did last. */
    Optional<WorkType> findByVehicleIdAndJobTemplateIdAndServiceRecordIdIsNull(UUID vehicleId, UUID jobTemplateId);

    /** Of each of these types, what was done last. */
    @Query("select w from WorkType w where w.vehicleId = :vehicleId and w.jobTemplateId in :jobTemplateIds and "
            + IS_LAST)
    List<WorkType> findLast(UUID vehicleId, Collection<UUID> jobTemplateIds);

    /** By name. Without templates that are gone. */
    @Query("""
            select new com.carservice.maintenance.TypeOfJob(w.serviceRecordId, t.id, t.name)
            from WorkType w join JobTemplate t on t.id = w.jobTemplateId
            where w.serviceRecordId in :serviceRecordIds order by t.name, t.id""")
    List<TypeOfJob> findOfJobs(Collection<UUID> serviceRecordIds);
}
