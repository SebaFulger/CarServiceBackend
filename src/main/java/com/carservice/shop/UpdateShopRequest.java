package com.carservice.shop;

import com.carservice.common.Language;
import com.carservice.common.PhoneFormat;
import com.carservice.common.ValidEmail;
import com.carservice.common.web.InputText;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

record UpdateShopRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 20) String taxId,
        @Pattern(regexp = PhoneFormat.REGEX) String phone,
        @ValidEmail @Size(max = ValidEmail.MAX_LENGTH) String email,

        @Size(max = 200) @Pattern(regexp = "^https?://[^\\s]+$")
        String website,

        @Size(max = 200) String address,
        @Size(max = 80) String city,
        @NotNull Currency currency,
        @NotNull Language language,

        @DecimalMin("0") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2)
        BigDecimal labourRate,

        @Size(max = 500) String reportFooter,
        @NotNull Integer version) {

    UpdateShopRequest {
        email = InputText.lowercase(email);
    }

    ShopDetails details() {
        return new ShopDetails(
                name, taxId, phone, email, website, address, city, currency, language, labourRate, reportFooter);
    }
}
