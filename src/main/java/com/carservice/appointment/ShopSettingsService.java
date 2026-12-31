package com.carservice.appointment;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.DayOfWeek;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ShopSettingsService {

    private final ShopSettingsRepository settings;
    private final OpeningDayRepository days;
    private final AuditLog auditLog;
    private final Clock clock;

    ShopSettingsService(ShopSettingsRepository settings, OpeningDayRepository days, AuditLog auditLog, Clock clock) {
        this.settings = settings;
        this.days = days;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /** With one view of the database, or the version could be from before a change and the hours from after it. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ShopSettingsResponse get() {
        return settings.find()
                .map(saved -> answer(storedHours(), saved.getVersion()))
                .orElseGet(() -> answer(OpeningHours.USUAL, ShopSettings.NEVER_SAVED));
    }

    @Transactional
    ShopSettingsResponse update(SignedInUser me, UpdateShopSettingsRequest request) {
        requirePossible(request.openingHours());
        if (!request.notices().isEmpty()) {
            // Nothing sends messages yet, and nobody should believe that they are on.
            throw ApiException.invalidField("notices", FieldErrorCode.INVALID_VALUE);
        }
        ShopSettings saved = settings.findAndLock().orElse(null);
        if (request.version() != (saved == null ? ShopSettings.NEVER_SAVED : saved.getVersion())) {
            throw new ApiException(ErrorCode.STALE_VERSION);
        }
        List<OpeningHours> before = saved == null ? OpeningHours.USUAL : storedHours();
        List<OpeningHours> after = request.openingHours().stream()
                .sorted(Comparator.comparing(OpeningHours::weekday))
                .toList();
        if (saved == null || !after.equals(before)) {
            // There is no row to lock before the first time. Then the database refuses the second of two owners.
            saved = saved == null ? new ShopSettings() : saved;
            saved.changed(clock.instant());
            settings.saveAndFlush(saved);
            days.deleteAll();
            days.saveAll(after.stream().map(OpeningDay::new).toList());
            auditLog.recordChange(
                    me.userId(),
                    AuditAction.UPDATED,
                    AuditSubject.SHOP,
                    me.shopId(),
                    new ShopSettingsDetails(before),
                    new ShopSettingsDetails(after));
        }
        return answer(after, saved.getVersion());
    }

    private List<OpeningHours> storedHours() {
        return days.findAllByOrderByWeekday().stream().map(OpeningDay::hours).toList();
    }

    private static ShopSettingsResponse answer(List<OpeningHours> hours, int version) {
        return new ShopSettingsResponse(hours, List.of(), SmsUsage.NONE, version);
    }

    private static void requirePossible(List<OpeningHours> hours) {
        Set<DayOfWeek> seen = EnumSet.noneOf(DayOfWeek.class);
        for (int i = 0; i < hours.size(); i++) {
            OpeningHours ofDay = hours.get(i);
            if (!seen.add(ofDay.weekday())) {
                throw ApiException.invalidField("openingHours[" + i + "].weekday", FieldErrorCode.INVALID_VALUE);
            }
            if (!ofDay.closes().isAfter(ofDay.opens())) {
                throw ApiException.invalidField("openingHours[" + i + "].closes", FieldErrorCode.OUT_OF_RANGE);
            }
        }
    }
}
