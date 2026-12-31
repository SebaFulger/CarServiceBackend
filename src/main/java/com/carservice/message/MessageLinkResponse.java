package com.carservice.message;

import com.carservice.common.Language;
import org.jspecify.annotations.Nullable;

/** @param stopped whether the shop sends them nothing any more already */
record MessageLinkResponse(String shopName, @Nullable String shopPhone, Language language, boolean stopped) {}
