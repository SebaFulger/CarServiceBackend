package com.carservice.shop;

import com.carservice.common.Versioned;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** The tenant itself. Hibernate does not filter it, so it is only ever loaded by the id in the session. */
@Entity
@Table(name = "shops")
@EntityListeners(AuditingEntityListener.class)
public class Shop implements Versioned {

    @Id
    private UUID id;

    private String name;
    private String taxId;
    private String phone;
    private String address;
    private String city;
    private String currency;
    private ZoneId timeZone;

    @Enumerated(EnumType.STRING)
    private ShopStatus status;

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    @Version
    private Integer version;

    protected Shop() {}

    /** The id is chosen by the caller, who needs it to open the tenant scope for the first owner. */
    public Shop(UUID id, String name) {
        this.id = id;
        this.name = name;
        this.currency = "RON";
        this.timeZone = ZoneId.of("Europe/Bucharest");
        this.status = ShopStatus.ACTIVE;
    }

    public void updateDetails(
            String name,
            @Nullable String taxId,
            @Nullable String phone,
            @Nullable String address,
            @Nullable String city) {
        this.name = name;
        this.taxId = taxId;
        this.phone = phone;
        this.address = address;
        this.city = city;
    }

    public boolean isActive() {
        return status == ShopStatus.ACTIVE;
    }

    /** The calendar day in the shop, which for two or three hours each night is not the day in UTC. */
    public LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(timeZone));
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public @Nullable String getTaxId() {
        return taxId;
    }

    public @Nullable String getPhone() {
        return phone;
    }

    public @Nullable String getAddress() {
        return address;
    }

    public @Nullable String getCity() {
        return city;
    }

    public String getCurrency() {
        return currency;
    }

    public ZoneId getTimeZone() {
        return timeZone;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public Integer getVersion() {
        return version;
    }
}
