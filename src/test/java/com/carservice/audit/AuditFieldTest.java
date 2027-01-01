package com.carservice.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class AuditFieldTest {

    /** The first row of the table in ADR 0010. Whatever is added here can never be erased. */
    @Test
    void keepsTheValuesOfNothingThatSaysSomethingAboutAPerson() {
        assertThat(Arrays.stream(AuditField.values())
                        .filter(AuditField::keepsValues)
                        .map(AuditField::toString))
                .containsExactly(
                        "active",
                        "appointmentId",
                        "contentType",
                        "currency",
                        "customerId",
                        "day",
                        "doneKm",
                        "doneOn",
                        "emailConsent",
                        "endTime",
                        "expiresAt",
                        "fromDay",
                        "inspectionExpiresOn",
                        "insuranceExpiresOn",
                        "intervalKm",
                        "intervalMonths",
                        "jobTemplateId",
                        "jobTemplateIds",
                        "kind",
                        "labourRate",
                        "language",
                        "lines",
                        "marketingConsent",
                        "mechanicId",
                        "mileageKm",
                        "notices",
                        "roadTaxExpiresOn",
                        "role",
                        "serviceDate",
                        "serviceRecordId",
                        "sizeBytes",
                        "smsConsent",
                        "startTime",
                        "status",
                        "toDay",
                        "total",
                        "vehicleId");
    }

    @Test
    void findsAFieldByItsNameInTheApi() {
        assertThat(AuditField.named("mileageKm")).contains(AuditField.MILEAGE_KM);
        assertThat(AuditField.named("MILEAGE_KM")).isEmpty();
        assertThat(AuditField.named("fromANewerRelease")).isEmpty();
    }
}
