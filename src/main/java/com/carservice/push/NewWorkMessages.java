package com.carservice.push;

import com.carservice.common.text.Texts;
import com.carservice.servicerecord.WorkAssigned;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.TenantScope;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells someone that they have a new job. After the transaction, so that nobody hears of a job that was not saved, and in
 * threads of its own, so that nobody waits for Apple or Google.
 */
@Component
class NewWorkMessages {

    private static final Logger log = LoggerFactory.getLogger(NewWorkMessages.class);

    private static final String APP = "CarService";
    private static final int THREADS = 2;
    private static final int MOST_WAITING = 1_000;

    private final Texts<PushText> texts = new Texts<>("push", PushText.class);

    /** What does not fit any more is dropped: it would come too late anyway. */
    private final ExecutorService deliveries = new ThreadPoolExecutor(
            THREADS,
            THREADS,
            0,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MOST_WAITING),
            Thread.ofPlatform().daemon().name("push-", 1).factory(),
            new ThreadPoolExecutor.DiscardPolicy());

    private final PushDevices devices;
    private final OpenSessionRepository sessions;
    private final ShopRepository shops;
    private final Map<PushPlatform, PushService> services;
    private final Clock clock;

    NewWorkMessages(
            PushDevices devices,
            OpenSessionRepository sessions,
            ShopRepository shops,
            List<PushService> services,
            Clock clock) {
        this.devices = devices;
        this.sessions = sessions;
        this.shops = shops;
        this.services = services.stream().collect(Collectors.toMap(PushService::platform, Function.identity()));
        this.clock = clock;
    }

    @TransactionalEventListener
    void tell(WorkAssigned event) {
        if (!services.isEmpty()) {
            deliveries.execute(() -> TenantScope.inShop(event.shopId(), () -> deliver(event)));
        }
    }

    private void deliver(WorkAssigned event) {
        try {
            List<PushDevice> phones = phonesOf(event.mechanicId());
            if (!phones.isEmpty()) {
                Shop shop = shops.findById(event.shopId()).orElseThrow();
                var message = new PushMessage(
                        APP,
                        texts.in(shop.getLanguage(), PushText.NEW_WORK),
                        "/service-records/" + event.serviceRecordId());
                phones.forEach(phone -> send(phone, message));
            }
        } catch (RuntimeException e) {
            log.error("Could not tell anyone about work {}", event.serviceRecordId(), e);
        }
    }

    /**
     * Sessions are asked again. The trigger that forgets a phone does not see one that is registering at that moment, and
     * a session that has only expired is deleted at night.
     */
    private List<PushDevice> phonesOf(UUID userId) {
        List<PushDevice> phones = devices.findOf(userId);
        Set<UUID> open =
                sessions.findOpen(phones.stream().map(PushDevice::sessionId).toList(), clock.instant());
        return phones.stream().filter(phone -> open.contains(phone.sessionId())).toList();
    }

    private void send(PushDevice phone, PushMessage message) {
        PushService service = services.get(phone.platform());
        if (service != null && !service.send(phone.token(), message)) {
            devices.forget(phone);
        }
    }

    @PreDestroy
    void stop() {
        deliveries.shutdown();
    }
}
