package com.carservice.report;

import com.carservice.report.WorkReportResponse.BestCustomer;
import com.carservice.report.WorkReportResponse.Month;
import com.carservice.report.WorkReportResponse.Type;
import com.carservice.servicerecord.ServiceRecord;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Counts and sums, made by the database. Work counts once it is finished, on the day of the work and not on the one it was
 * entered. Both days of a period count.
 */
interface WorkNumbers extends Repository<ServiceRecord, UUID> {

    /** @param mechanicId null for everybody */
    @Query("""
            select new com.carservice.report.OpenJobs(count(r), min(r.serviceDate)) from ServiceRecord r
            where r.status in (DRAFT, IN_PROGRESS) and r.mechanicId = coalesce(:mechanicId, r.mechanicId)""")
    OpenJobs countOpen(@Nullable UUID mechanicId);

    @Query("select new com.carservice.report.JobsAndTotal(count(r), coalesce(sum(r.total), 0.00bd))"
            + " from ServiceRecord r " + FINISHED)
    JobsAndTotal addUp(LocalDate from, LocalDate to);

    /** Only those with work. */
    @Query("""
            select new com.carservice.report.WorkReportResponse$Month(
                year(r.serviceDate), month(r.serviceDate), count(r), sum(r.total))
            from ServiceRecord r
            """ + FINISHED + "group by year(r.serviceDate), month(r.serviceDate)")
    List<Month> addUpMonths(LocalDate from, LocalDate to);

    /** The most common first. Without templates that are gone. */
    @Query("""
            select new com.carservice.report.WorkReportResponse$Type(t.id, t.name, count(r))
            from ServiceRecord r
                 join WorkType w on w.serviceRecordId = r.id
                 join JobTemplate t on t.id = w.jobTemplateId
            """ + FINISHED + "group by t.id, t.name order by count(r) desc, t.name, t.id")
    List<Type> findMostCommonTypes(LocalDate from, LocalDate to, Limit limit);

    @Query("select count(r) from ServiceRecord r " + FINISHED + """
            and not exists (
                select 1 from WorkType w join JobTemplate t on t.id = w.jobTemplateId where w.serviceRecordId = r.id)""")
    int countWithoutType(LocalDate from, LocalDate to);

    /** The one with the highest total first. */
    @Query("""
            select new com.carservice.report.WorkReportResponse$BestCustomer(
                c.id, c.name, c.phone, count(r), sum(r.total))
            from ServiceRecord r join Customer c on c.id = r.customerId
            """ + FINISHED + "group by c.id, c.name, c.phone order by sum(r.total) desc, c.name, c.id")
    List<BestCustomer> findBestCustomers(LocalDate from, LocalDate to, Limit limit);

    String FINISHED = "where r.status in (DONE, INVOICED) and r.serviceDate between :from and :to ";
}
