package com.carservice.message;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.Delivery;
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.mail.Mailer;
import com.carservice.shop.ShopRepository;
import com.carservice.sms.SmsGateway;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What one message does to the others of the same run. */
class MessageJobTest {

    private static final DueMessage BROKEN = new DueMessage(UUID.randomUUID(), UUID.randomUUID());
    private static final DueMessage NEXT = new DueMessage(UUID.randomUUID(), UUID.randomUUID());

    private final MessageQueue queue = mock();
    private final MessageOutbox outbox = mock();
    private final SmsGateway sms = mock();
    private final FeatureSwitches switches = mock();
    private final MessageJob job = new MessageJob(
            mock(MessagePlanner.class),
            queue,
            outbox,
            mock(Mailer.class),
            Optional.of(sms),
            mock(MessageNumbers.class),
            mock(ShopRepository.class),
            switches,
            Clock.systemUTC());

    @BeforeEach
    void letTwoBeDue() {
        when(switches.isOn(Feature.CUSTOMER_MESSAGES)).thenReturn(true);
        when(queue.findDue()).thenReturn(List.of(BROKEN, NEXT));
        when(queue.smsRoom()).thenReturn(new SmsRoom(10, Instant.EPOCH));
        when(sms.send(any(), any(), any())).thenReturn(Delivery.ACCEPTED);
        handOut(NEXT);
    }

    /** What has left was billed, so the next one needs to know anew how much room there is. */
    @Test
    void sendsTheOthersIfOneCannotBeSettled() {
        OutgoingMessage broken = handOut(BROKEN);
        doThrow(new IllegalStateException()).when(outbox).settle(broken, Delivery.ACCEPTED);

        job.sendDue();

        verify(sms).send(eq(NEXT.id()), any(), any());
        verify(queue, times(3)).smsRoom();
    }

    @Test
    void sendsTheOthersIfOneCannotBePostponed() {
        when(outbox.take(eq(BROKEN.shopId()), eq(BROKEN.id()), any())).thenThrow(new IllegalStateException());
        doThrow(new IllegalStateException()).when(outbox).postpone(BROKEN.id());

        job.sendDue();

        verify(sms).send(eq(NEXT.id()), any(), any());
    }

    /** They wait, and take their turns again afterwards. */
    @Test
    void leavesEverythingWhereItIsWhileMessagesAreSwitchedOff() {
        when(switches.isOn(Feature.CUSTOMER_MESSAGES)).thenReturn(false);

        job.sendDue();

        verifyNoInteractions(queue, outbox, sms);
    }

    private OutgoingMessage handOut(DueMessage due) {
        var message = new OutgoingMessage(due.shopId(), due.id(), null, new Sms("+40744123456", "x", 1), null);
        when(outbox.take(eq(due.shopId()), eq(due.id()), any())).thenReturn(Optional.of(message));
        return message;
    }
}
