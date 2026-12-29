package com.carservice.shop;

import com.carservice.common.Language;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

/** What owners enter about their shop, in the form it is stored. */
public record ShopDetails(
        String name,
        @Nullable String taxId,
        @Nullable String phone,
        @Nullable String email,
        @Nullable String website,
        @Nullable String address,
        @Nullable String city,
        Currency currency,
        Language language,
        @Nullable BigDecimal labourRate,
        @Nullable String reportFooter) {

    /** Always two decimals, as in the database. Never rounds: more is refused. */
    public ShopDetails {
        labourRate = labourRate == null ? null : labourRate.setScale(2);
    }
}
