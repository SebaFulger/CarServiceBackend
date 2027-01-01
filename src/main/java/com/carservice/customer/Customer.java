package com.carservice.customer;

import com.carservice.common.PhoneKey;
import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Someone who owns vehicles. Archived instead of deleted, because only an erasure removes a person (ADR 0011). */
@Entity
@Table(name = "customers")
public class Customer extends BusinessEntity {

    private String name;
    private String phone;
    private String email;
    private String address;
    private String notes;

    @Enumerated(EnumType.STRING)
    private ContactChannel preferredChannel;

    private Instant smsConsentAt;
    private Instant emailConsentAt;
    private Instant marketingConsentAt;

    /** Until somebody notes a new consent. */
    private Instant messagesStoppedAt;

    /** Computed by the database from name, phone and email. Only for queries. */
    @Column(insertable = false, updatable = false)
    private String searchText;

    private Instant archivedAt;

    protected Customer() {}

    Customer(CustomerDetails details, Instant now) {
        updateDetails(details, now);
    }

    final void updateDetails(CustomerDetails details, Instant now) {
        // A consent belongs to the address that was there. For a new one it has to be given again, and counts from now
        // on.
        boolean sameEmail = Objects.equals(email, details.email());
        boolean samePhone = Objects.equals(keyOf(phone), keyOf(details.phone()));
        this.name = details.name();
        this.phone = details.phone();
        this.email = details.email();
        this.address = details.address();
        this.notes = details.notes();
        this.preferredChannel = details.preferredChannel();
        this.smsConsentAt = consent(details.smsConsent(), samePhone ? smsConsentAt : null, now);
        this.emailConsentAt = consent(details.emailConsent(), sameEmail ? emailConsentAt : null, now);
        this.marketingConsentAt = consent(details.marketingConsent(), marketingConsentAt, now);
        if (agreesToAnything()) {
            this.messagesStoppedAt = null;
        }
    }

    private static @Nullable String keyOf(@Nullable String phone) {
        return phone == null ? null : PhoneKey.of(phone);
    }

    /** With the link in a message. Nobody is asked which ones they mean. */
    void stopMessages(Instant now) {
        this.smsConsentAt = null;
        this.emailConsentAt = null;
        this.marketingConsentAt = null;
        this.messagesStoppedAt = now;
    }

    public boolean agreesToAnything() {
        return smsConsentAt != null || emailConsentAt != null || marketingConsentAt != null;
    }

    public boolean agreesToEmail() {
        return emailConsentAt != null;
    }

    public boolean agreesToSms() {
        return smsConsentAt != null;
    }

    public boolean prefersSms() {
        return preferredChannel == ContactChannel.SMS;
    }

    /** The shop has to be able to say since when it may write, so saving again does not move the time. */
    private static @Nullable Instant consent(boolean given, @Nullable Instant since, Instant now) {
        if (!given) {
            return null;
        }
        return since != null ? since : now;
    }

    CustomerDetails details() {
        return new CustomerDetails(
                name,
                phone,
                email,
                address,
                notes,
                preferredChannel,
                smsConsentAt != null,
                emailConsentAt != null,
                marketingConsentAt != null);
    }

    void archive(Instant now) {
        this.archivedAt = now;
    }

    void restore() {
        this.archivedAt = null;
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    @Nullable
    Instant getSmsConsentAt() {
        return smsConsentAt;
    }

    @Nullable
    Instant getEmailConsentAt() {
        return emailConsentAt;
    }

    @Nullable
    Instant getMarketingConsentAt() {
        return marketingConsentAt;
    }

    public @Nullable Instant getMessagesStoppedAt() {
        return messagesStoppedAt;
    }

    public @Nullable String getPhone() {
        return phone;
    }

    public @Nullable String getEmail() {
        return email;
    }

    @Nullable
    Instant getArchivedAt() {
        return archivedAt;
    }
}
