package com.carservice.customer;

import com.carservice.common.PhoneFormat;
import com.carservice.common.ValidEmail;
import com.carservice.common.web.InputText;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record UpdateCustomerRequest(
        @NotBlank @Size(max = 120) String name,
        @Pattern(regexp = PhoneFormat.REGEX) String phone,
        @ValidEmail @Size(max = ValidEmail.MAX_LENGTH) String email,
        @Size(max = 200) String address,
        @Size(max = 2000) String notes,
        ContactChannel preferredChannel,
        Boolean smsConsent,
        Boolean emailConsent,
        Boolean marketingConsent,
        @NotNull Integer version) {

    UpdateCustomerRequest {
        email = InputText.lowercase(email);
    }

    CustomerDetails details() {
        return new CustomerDetails(
                name,
                phone,
                email,
                address,
                notes,
                preferredChannel,
                Boolean.TRUE.equals(smsConsent),
                Boolean.TRUE.equals(emailConsent),
                Boolean.TRUE.equals(marketingConsent));
    }
}
