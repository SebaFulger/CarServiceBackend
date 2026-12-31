package com.carservice.appointment;

import java.util.List;

/** What an owner chooses, as the audit log compares it. */
record ShopSettingsDetails(List<OpeningHours> openingHours) {}
