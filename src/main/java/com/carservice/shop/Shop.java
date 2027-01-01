package com.carservice.shop;

import com.carservice.common.Language;
import com.carservice.common.PhoneKey;
import com.carservice.common.Versioned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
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

    /** The database knows it too, in purge_shop(). */
    private static final Duration KEPT_AFTER_CLOSING = Duration.ofDays(30);

    @Id
    private UUID id;

    private String name;
    private String taxId;
    private String phone;
    private String email;
    private String website;
    private String address;
    private String city;

    @Enumerated(EnumType.STRING)
    private Currency currency;

    private ZoneId timeZone;

    @Enumerated(EnumType.STRING)
    private Language language;

    private BigDecimal labourRate;
    private String reportFooter;

    /** Of its file in the storage. */
    private String logoKey;

    @Enumerated(EnumType.STRING)
    private ShopStatus status;

    /** Set for as long as it can be opened again. It is suspended as well, which older releases understand. */
    private Instant closedAt;

    /** A platform admin has stopped its messages to customers. */
    @Column(insertable = false, updatable = false)
    private Instant messagesBlockedAt;

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    @Version
    private Integer version;

    protected Shop() {}

    /** The id is chosen by the caller, who needs it to open the tenant scope for the first owner. */
    public Shop(UUID id, String name, Language language) {
        this.id = id;
        this.name = name;
        this.currency = Currency.RON;
        this.timeZone = ZoneId.of("Europe/Bucharest");
        this.language = language;
        this.status = ShopStatus.ACTIVE;
    }

    void updateDetails(ShopDetails details) {
        this.name = details.name();
        this.taxId = details.taxId();
        this.phone = details.phone();
        this.email = details.email();
        this.website = details.website();
        this.address = details.address();
        this.city = details.city();
        this.currency = details.currency();
        this.language = details.language();
        this.labourRate = details.labourRate();
        this.reportFooter = details.reportFooter();
    }

    void changeLogo(@Nullable String key) {
        this.logoKey = key;
    }

    public void close(Instant now) {
        this.status = ShopStatus.SUSPENDED;
        this.closedAt = now;
    }

    public ShopDetails details() {
        return new ShopDetails(
                name, taxId, phone, email, website, address, city, currency, language, labourRate, reportFooter);
    }

    public boolean isActive() {
        return status == ShopStatus.ACTIVE;
    }

    public boolean mayWriteToCustomers() {
        return isActive() && !areMessagesBlocked() && !hasPremiumNumber();
    }

    public boolean areMessagesBlocked() {
        return messagesBlockedAt != null;
    }

    /** Nobody gets a message that tells them to call a number which costs extra. */
    public boolean hasPremiumNumber() {
        return PhoneKey.isPremium(phone);
    }

    /** When everything the shop has is erased for good. Empty unless it is closed. */
    public Optional<Instant> getErasedAfter() {
        return Optional.ofNullable(closedAt).map(closed -> closed.plus(KEPT_AFTER_CLOSING));
    }

    /** The calendar day in the shop, which for two or three hours each night is not the day in UTC. */
    public LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(timeZone));
    }

    /** Whether it was opened less than this ago. */
    public boolean isYoungerThan(Duration age, Instant now) {
        return now.isBefore(createdAt.plus(age));
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public @Nullable String getCity() {
        return city;
    }

    public Currency getCurrency() {
        return currency;
    }

    public ZoneId getTimeZone() {
        return timeZone;
    }

    public Language getLanguage() {
        return language;
    }

    public @Nullable BigDecimal getLabourRate() {
        return labourRate;
    }

    public @Nullable String getLogoKey() {
        return logoKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public Integer getVersion() {
        return version;
    }
}
