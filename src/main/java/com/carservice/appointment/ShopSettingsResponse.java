package com.carservice.appointment;

import java.util.List;

/** @param version -1 as long as nobody has saved any */
record ShopSettingsResponse(List<OpeningHours> openingHours, List<NoticeKind> notices, SmsUsage sms, int version) {}
