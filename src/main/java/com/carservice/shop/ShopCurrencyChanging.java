package com.carservice.shop;

import java.util.UUID;

/**
 * Published before a shop gets another currency, while it is locked. Whoever has amounts in the old one has to refuse it
 * with {@code CURRENCY_LOCKED}: the numbers would stay and mean something else.
 */
public record ShopCurrencyChanging(UUID shopId) {}
