package com.carservice.appointment;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * @param version -1 as long as nobody has saved any
 * @param barrier why the shop sends nothing at all, whatever it has chosen
 */
record ShopSettingsResponse(
        List<OpeningHours> openingHours,
        List<NoticeKind> notices,
        SmsUsage sms,
        int version,
        @Nullable MessageBarrier barrier) {}
