package com.carservice.document;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.servicerecord.WorkLineResponse;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.ShopToken;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads what a report shows, with one view of the database: the total of a job must not be from before a change and its
 * lines from after it.
 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class ReportReader {

    private static final int MOST_JOBS = 500;

    private final ReportRepository reports;
    private final ShareLinkRepository links;
    private final ShopRepository shops;
    private final Clock clock;

    ReportReader(ReportRepository reports, ShareLinkRepository links, ShopRepository shops, Clock clock) {
        this.reports = reports;
        this.links = links;
        this.shops = shops;
        this.clock = clock;
    }

    Report history(UUID shopId, UUID vehicleId) {
        Report.Car car = reports.findCar(vehicleId).orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        List<ReportJob> jobs = reports.findFinishedJobs(vehicleId, Limit.of(MOST_JOBS + 1));
        boolean tooMany = jobs.size() > MOST_JOBS;
        return report(
                shopId,
                DocumentText.HISTORY,
                car,
                reports.findOwner(vehicleId).orElse(null),
                tooMany ? jobs.subList(0, MOST_JOBS) : jobs,
                tooMany);
    }

    /** In any status. The report says so if the work is not finished. */
    Report job(UUID shopId, UUID serviceRecordId) {
        ReportJob job = reports.findJob(serviceRecordId)
                .orElseThrow(() -> new ApiException(ErrorCode.SERVICE_RECORD_NOT_FOUND));
        return report(
                shopId,
                DocumentText.JOB_REPORT,
                reports.findCar(job.vehicleId()).orElseThrow(),
                reports.findOwnerAt(serviceRecordId).orElse(null),
                List.of(job),
                false);
    }

    /**
     * What a share link shows. Whatever has stopped it is asked for in one query, so that no refusal takes longer than
     * another and tells why.
     */
    ReportForStrangers shared(ShopToken token) {
        ShareLinkDetails link = workingLink(token);
        Report report = link.serviceRecordId() == null
                ? history(token.shopId(), link.vehicleId())
                : finishedJob(token.shopId(), link.serviceRecordId());
        return new ReportForStrangers(report, link.expiresAt());
    }

    ShareLinkDetails workingLink(ShopToken token) {
        return links.findWorking(token.hash(), clock.instant())
                .map(ShareLink::details)
                .orElseThrow(() -> new ApiException(ErrorCode.LINK_NOT_VALID));
    }

    /** Empty until the job is finished. The link may be older than that. */
    private Report finishedJob(UUID shopId, UUID serviceRecordId) {
        Report report = job(shopId, serviceRecordId);
        return new Report(
                report.title(),
                report.shop(),
                report.logoKey(),
                report.madeOn(),
                report.car(),
                report.owner(),
                report.jobs().stream().filter(Report.Job::finished).toList(),
                false);
    }

    private Report report(
            UUID shopId,
            DocumentText title,
            Report.Car car,
            Report.@Nullable Owner owner,
            List<ReportJob> jobs,
            boolean olderLeftOut) {
        Shop shop = shops.findById(shopId).orElseThrow();
        return new Report(
                title, shop.details(), shop.getLogoKey(), shop.today(clock), car, owner, withLines(jobs), olderLeftOut);
    }

    private List<Report.Job> withLines(List<ReportJob> jobs) {
        Map<UUID, List<WorkLineResponse>> lines = reports
                .findLines(jobs.stream().map(ReportJob::id).toList())
                .stream()
                .collect(Collectors.groupingBy(
                        ReportLine::serviceRecordId, Collectors.mapping(ReportLine::line, Collectors.toList())));
        return jobs.stream()
                .map(job -> job.with(lines.getOrDefault(job.id(), List.of())))
                .toList();
    }
}
