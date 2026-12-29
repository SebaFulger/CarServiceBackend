package com.carservice.shop;

import com.carservice.common.PhoneFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record UpdateShopRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 20) String taxId,
        @Pattern(regexp = PhoneFormat.REGEX) String phone,
        @Size(max = 200) String address,
        @Size(max = 80) String city,
        @NotNull Integer version) {

    ShopDetails details() {
        return new ShopDetails(name, taxId, phone, address, city);
    }
}
