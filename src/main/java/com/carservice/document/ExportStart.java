package com.carservice.document;

import com.carservice.common.Language;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Which rows a file will have, and in which order. Each is read later and then as it is by then, but none is missing or
 * there twice because somebody has changed its date meanwhile.
 *
 * @param language of the shop
 * @param zone decides on which day something happened
 */
record ExportStart(List<UUID> ids, Language language, ZoneId zone) {}
