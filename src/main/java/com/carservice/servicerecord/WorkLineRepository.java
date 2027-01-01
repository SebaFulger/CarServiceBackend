package com.carservice.servicerecord;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface WorkLineRepository extends Repository<WorkLine, UUID> {

    List<WorkLine> saveAll(Iterable<WorkLine> lines);

    List<WorkLine> findByServiceRecordIdOrderByPosition(UUID serviceRecordId);

    /** With what the database has computed, also for lines that were saved in this transaction. */
    @Query("""
            select new com.carservice.servicerecord.WorkLineResponse(
                l.kind, l.description, l.quantity, l.unitPrice, l.lineTotal)
            from WorkLine l where l.serviceRecordId = :serviceRecordId order by l.position""")
    List<WorkLineResponse> findWithTotals(UUID serviceRecordId);

    /** Those of one job follow each other in their order. */
    @Query("""
            select new com.carservice.servicerecord.LineOfRecord(
                l.serviceRecordId, l.kind, l.description, l.quantity, l.unitPrice, l.lineTotal)
            from WorkLine l where l.serviceRecordId in :serviceRecordIds order by l.serviceRecordId, l.position""")
    List<LineOfRecord> findOfRecords(Collection<UUID> serviceRecordIds);

    @Modifying
    @Query("delete from WorkLine l where l.serviceRecordId = :serviceRecordId")
    void deleteAllOf(UUID serviceRecordId);
}
