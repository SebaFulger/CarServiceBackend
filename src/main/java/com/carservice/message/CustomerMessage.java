package com.carservice.message;

import com.carservice.customer.ContactChannel;
import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One thing that a customer was told, or should have been: queue and log in one. After an erasure only what is needed to
 * count it is left. The text is nowhere, because it follows from the kind.
 */
@Entity
@Table(name = "customer_messages")
class CustomerMessage extends TenantOwnedEntity {

    /** Behind the occasion of a notice that says so, for whoever asks what its customer counts on. */
    static final String CANCELLED = "/CANCELLED";

    private static final Duration FIRST_WAIT = Duration.ofMinutes(5);
    private static final Duration LONGEST_TRY = Duration.ofDays(1);

    private UUID customerId;
    private UUID vehicleId;

    @Enumerated(EnumType.STRING)
    private MessageKind kind;

    /** The vehicle, the type of work or the appointment. */
    private UUID subjectId;

    /** Which time this is. Together with the four above there is only one of it. */
    private String occasion;

    private LocalDate aboutOn;

    @Enumerated(EnumType.STRING)
    private ContactChannel channel;

    private String recipient;

    @Enumerated(EnumType.STRING)
    private MessageStatus status;

    @Enumerated(EnumType.STRING)
    private MessageReason reason;

    /** Once it is on its way, when it was handed over. */
    private Instant dueAt;

    private Instant expiresAt;
    private int attempts;

    /** Of an SMS, and only of one that may have been taken. */
    private short parts;

    private String linkHash;
    private UUID createdBy;
    private Instant createdAt;
    private Instant sentAt;

    protected CustomerMessage() {}

    private CustomerMessage(PlannedMessage planned, ContactChannel channel, MessageStatus status, Instant now) {
        this.customerId = planned.customerId();
        this.vehicleId = planned.vehicleId();
        this.kind = planned.kind();
        this.subjectId = planned.subjectId();
        this.occasion = planned.occasion();
        this.aboutOn = planned.aboutOn();
        this.dueAt = planned.dueAt();
        this.expiresAt = planned.expiresAt();
        this.channel = channel;
        this.status = status;
        this.createdAt = now;
    }

    static CustomerMessage waiting(PlannedMessage planned, ContactChannel channel, Instant now) {
        return new CustomerMessage(planned, channel, MessageStatus.WAITING, now);
    }

    /** Due while nobody knew whether it had been sent before the restore. */
    static CustomerMessage heldBack(PlannedMessage planned, ContactChannel channel, Instant now) {
        var message = new CustomerMessage(planned, channel, MessageStatus.SKIPPED, now);
        message.reason = MessageReason.RESTORED;
        return message;
    }

    /** A colleague has spoken to the customer. */
    static CustomerMessage called(PlannedMessage planned, UUID by, Instant now) {
        var message = new CustomerMessage(planned, ContactChannel.PHONE, MessageStatus.SENT, now);
        message.createdBy = by;
        message.sentAt = now;
        return message;
    }

    boolean goesTo(PlannedMessage planned) {
        return customerId.equals(planned.customerId()) && vehicleId.equals(planned.vehicleId());
    }

    /** What it is about has changed, and it waits already. When it leaves stays, and so does the end of what was tried. */
    void follow(PlannedMessage planned) {
        this.aboutOn = planned.aboutOn();
        if (!wasTried() || planned.expiresAt().isBefore(expiresAt)) {
            this.expiresAt = planned.expiresAt();
        }
    }

    boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    /** From here on nobody knows whether it has arrived, until the provider says so. */
    void handOver(OutgoingMessage outgoing, String linkHash, LocalDate aboutOn, Instant now) {
        this.channel = outgoing.channel();
        this.recipient = outgoing.recipient();
        this.parts = (short) outgoing.parts();
        this.linkHash = linkHash;
        this.aboutOn = aboutOn;
        String which = saysCancelled() ? occasion.substring(0, occasion.length() - CANCELLED.length()) : occasion;
        this.occasion = outgoing.cancels() ? which + CANCELLED : which;
        this.status = MessageStatus.UNKNOWN;
        this.dueAt = now;
        this.sentAt = now;
        this.attempts++;
    }

    void accepted() {
        this.status = MessageStatus.SENT;
    }

    /** Nothing has left, and it may be tried again at this time, but not for longer than a day. */
    void tryAgainAt(Instant next, Instant now) {
        takeBack();
        if (attempts == 1 && expiresAt.isAfter(now.plus(LONGEST_TRY))) {
            this.expiresAt = now.plus(LONGEST_TRY);
        }
        if (isExpired(next)) {
            fail(MessageReason.GAVE_UP);
        } else {
            this.status = MessageStatus.WAITING;
            this.dueAt = next;
        }
    }

    /** Longer each time. */
    Instant nextTry(Instant now) {
        return now.plus(FIRST_WAIT.multipliedBy(1L << Math.min(attempts - 1, 10)));
    }

    /** Something of ours went wrong before it could be handed over. */
    void countFailure() {
        this.attempts++;
    }

    /** Which way it will go, as far as anybody can say. It is decided when it leaves. */
    void expect(ContactChannel channel) {
        this.channel = channel;
    }

    /** What was tried before does not count any more, or it would look like something that is stuck. */
    void startAgainAt(Instant next) {
        this.dueAt = next;
        this.attempts = 0;
    }

    void waitUntil(Instant allowed) {
        this.dueAt = allowed;
    }

    void fail(MessageReason why) {
        takeBack();
        this.status = MessageStatus.FAILED;
        this.reason = why;
    }

    /**
     * Nobody was asked to send it, because this address cannot work.
     *
     * @param typed as it is on the customer, so that the shop finds it there
     */
    void refuse(ContactChannel channel, String typed) {
        fail(MessageReason.ADDRESS_REFUSED);
        this.channel = channel;
        this.recipient = typed;
    }

    void skip(MessageReason why) {
        takeBack();
        this.status = MessageStatus.SKIPPED;
        this.reason = why;
    }

    private void takeBack() {
        this.sentAt = null;
        this.linkHash = null;
        this.parts = 0;
    }

    /** Of one that waits: a provider has refused it for now. */
    boolean wasHandedOver() {
        return recipient != null;
    }

    /** Once it is on its way. */
    boolean saysCancelled() {
        return occasion.endsWith(CANCELLED);
    }

    boolean wasTried() {
        return attempts > 0;
    }

    /** Its customer is gone, and nothing says any more who they were. */
    boolean isErased() {
        return customerId == null;
    }

    /** Not for an appointment, which is told by comparing what the customer knows. */
    Topic topic() {
        return new Topic(customerId, vehicleId, kind, subjectId, Topic.sinceOf(occasion));
    }

    UUID getCustomerId() {
        return customerId;
    }

    UUID getVehicleId() {
        return vehicleId;
    }

    MessageKind getKind() {
        return kind;
    }

    UUID getSubjectId() {
        return subjectId;
    }

    String getOccasion() {
        return occasion;
    }

    MessageStatus getStatus() {
        return status;
    }

    @Nullable
    String getRecipient() {
        return recipient;
    }

    LocalDate getAboutOn() {
        return aboutOn;
    }

    ContactChannel getChannel() {
        return channel;
    }

    @Nullable
    MessageReason getReason() {
        return reason;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getDueAt() {
        return dueAt;
    }

    @Nullable
    Instant getSentAt() {
        return sentAt;
    }
}
