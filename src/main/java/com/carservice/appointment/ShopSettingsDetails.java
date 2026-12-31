package com.carservice.appointment;

import java.util.List;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * What an owner chooses, as the audit log compares it.
 *
 * @param notices as text, because of a list the log keeps only the length. Null if there are none
 */
record ShopSettingsDetails(
        List<OpeningHours> openingHours, @Nullable String notices) {

    static ShopSettingsDetails of(List<OpeningHours> openingHours, List<NoticeKind> notices) {
        String names = notices.stream().map(NoticeKind::name).collect(Collectors.joining(", "));
        return new ShopSettingsDetails(openingHours, names.isEmpty() ? null : names);
    }
}
