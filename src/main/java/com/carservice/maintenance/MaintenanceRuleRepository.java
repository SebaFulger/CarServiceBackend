package com.carservice.maintenance;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface MaintenanceRuleRepository extends Repository<MaintenanceRule, UUID> {

    MaintenanceRule save(MaintenanceRule rule);

    MaintenanceRule saveAndFlush(MaintenanceRule rule);

    void delete(MaintenanceRule rule);

    /**
     * Those of a vehicle, with these types before the others. Locked, because whoever deletes a template deletes its rules
     * without locking their vehicles.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select r from MaintenanceRule r where r.vehicleId = :vehicleId
            order by case when r.jobTemplateId in :first then 0 else 1 end, r.id""")
    List<MaintenanceRule> findAndLock(UUID vehicleId, Collection<UUID> first, Limit limit);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from MaintenanceRule r where r.vehicleId = :vehicleId and r.jobTemplateId = :jobTemplateId")
    Optional<MaintenanceRule> findAndLock(UUID vehicleId, UUID jobTemplateId);

    @Modifying
    @Query("delete from MaintenanceRule r where r.jobTemplateId = :jobTemplateId")
    void deleteAllOfTemplate(UUID jobTemplateId);

    /** The first due first, those without a day last, and at the very end those that wait for work. */
    @Query(
            ANSWERS
                    + " where r.vehicleId = :vehicleId order by r.dueOn nulls last, case when r.lastDoneOn is null then 1 else 0 end, t.name, t.id")
    List<MaintenanceResponse> findAnswers(UUID vehicleId, Limit limit);

    @Query(ANSWERS + " where r.vehicleId = :vehicleId and r.jobTemplateId = :jobTemplateId")
    MaintenanceResponse findAnswer(UUID vehicleId, UUID jobTemplateId);

    /** With what the database has computed, also for a rule that was saved in this transaction. */
    String ANSWERS = """
            select new com.carservice.maintenance.MaintenanceResponse(
                t.id, t.name, r.intervalKm, r.intervalMonths, r.ownInterval, r.lastDoneOn, r.lastDoneKm,
                w.serviceRecordId, r.nextDueOn, r.nextDueKm, r.dueOn, r.version)
            from MaintenanceRule r
                 join JobTemplate t on t.id = r.jobTemplateId
                 left join WorkType w on w.vehicleId = r.vehicleId and w.jobTemplateId = r.jobTemplateId and\s""" + WorkTypeRepository.IS_LAST;
}
