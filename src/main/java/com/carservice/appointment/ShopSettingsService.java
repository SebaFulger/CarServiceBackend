package com.carservice.appointment;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.PhoneKey;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.DayOfWeek;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ShopSettingsService {

    private final ShopSettingsRepository settings;
    private final OpeningDayRepository days;
    private final ShopRepository shops;
    private final AuditLog auditLog;
    private final Clock clock;

    ShopSettingsService(
            ShopSettingsRepository settings,
            OpeningDayRepository days,
            ShopRepository shops,
            AuditLog auditLog,
            Clock clock) {
        this.settings = settings;
        this.days = days;
        this.shops = shops;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /** With one view of the database, or the version could be from before a change and the hours from after it. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ShopSettingsResponse get(SignedInUser me) {
        String phone = phoneOf(me);
        return settings.find()
                .map(saved -> answer(storedHours(), saved.notices(), phone, saved.getVersion()))
                .orElseGet(() -> answer(OpeningHours.USUAL, List.of(), phone, ShopSettings.NEVER_SAVED));
    }

    @Transactional
    ShopSettingsResponse update(SignedInUser me, UpdateShopSettingsRequest request) {
        requirePossible(request.openingHours());
        // Whoever gets a message has to be able to call the shop, and for no more than any other call.
        String phone = phoneOf(me);
        if (!request.notices().isEmpty() && (phone == null || PhoneKey.isPremium(phone))) {
            throw ApiException.invalidField("notices", FieldErrorCode.INVALID_VALUE);
        }
        ShopSettings saved = settings.findAndLock().orElse(null);
        if (request.version() != (saved == null ? ShopSettings.NEVER_SAVED : saved.getVersion())) {
            throw new ApiException(ErrorCode.STALE_VERSION);
        }
        var before = saved == null
                ? ShopSettingsDetails.of(OpeningHours.USUAL, List.of())
                : ShopSettingsDetails.of(storedHours(), saved.notices());
        List<OpeningHours> hours = request.openingHours().stream()
                .sorted(Comparator.comparing(OpeningHours::weekday))
                .toList();
        List<NoticeKind> notices =
                request.notices().stream().distinct().sorted().toList();
        var after = ShopSettingsDetails.of(hours, notices);
        if (saved == null || !after.equals(before)) {
            // There is no row to lock before the first time. Then the database refuses the second of two owners.
            saved = saved == null ? new ShopSettings() : saved;
            saved.change(notices, clock.instant());
            settings.saveAndFlush(saved);
            days.deleteAll();
            days.saveAll(hours.stream().map(OpeningDay::new).toList());
            auditLog.recordChange(me.userId(), AuditAction.UPDATED, AuditSubject.SHOP, me.shopId(), before, after);
        }
        return answer(hours, notices, phone, saved.getVersion());
    }

    private List<OpeningHours> storedHours() {
        return days.findAllByOrderByWeekday().stream().map(OpeningDay::hours).toList();
    }

    private @Nullable String phoneOf(SignedInUser me) {
        return shops.findById(me.shopId()).orElseThrow().details().phone();
    }

    private static ShopSettingsResponse answer(
            List<OpeningHours> hours, List<NoticeKind> notices, @Nullable String phone, int version) {
        MessageBarrier barrier = PhoneKey.isPremium(phone) ? MessageBarrier.PREMIUM_NUMBER : null;
        return new ShopSettingsResponse(hours, notices, SmsUsage.NONE, version, barrier);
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
