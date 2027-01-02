package com.carservice.push;

import com.carservice.common.text.Texts;
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.TenantScope;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Hands sentences of ours to the phones of a colleague, in threads of its own, so that nobody waits for Apple or Google. */
@Component
class Notifier {

    private static final Logger log = LoggerFactory.getLogger(Notifier.class);

    private static final String APP = "CarService";
    private static final int THREADS = 2;

    private final Texts<PushText> texts = new Texts<>("push", PushText.class);

    private final ShopTurns turns = new ShopTurns(THREADS);
    private final PushDevices devices;
    private final OpenSessionRepository sessions;
    private final ShopRepository shops;
    private final FeatureSwitches switches;
    private final Map<PushPlatform, PushService> services;
    private final Clock clock;

    Notifier(
            PushDevices devices,
            OpenSessionRepository sessions,
            ShopRepository shops,
            FeatureSwitches switches,
            List<PushService> services,
            Clock clock) {
        this.devices = devices;
        this.sessions = sessions;
        this.shops = shops;
        this.switches = switches;
        this.services = services.stream().collect(Collectors.toMap(PushService::platform, Function.identity()));
        this.clock = clock;
    }

    /**
     * Does this in the scope of the shop when it is its turn. Not at all without the keys of any platform, while a platform
     * admin has switched it off, or if too much of the shop waits already.
     */
    void whenItIsItsTurn(UUID shopId, Runnable work) {
        if (!services.isEmpty() && switches.isOn(Feature.PHONE_NOTIFICATIONS)) {
            turns.add(shopId, () -> TenantScope.inShop(shopId, () -> carryOut(shopId, work)));
        }
    }

    private static void carryOut(UUID shopId, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.error("Could not tell the colleagues in shop {}", shopId, e);
        }
    }

    /**
     * Once, on each phone of theirs.
     *
     * @param path the page that opens with it
     * @param keptFor see {@link PushMessage}
     */
    void tell(UUID shopId, UUID colleague, PushText sentence, String path, Duration keptFor) {
        List<PushDevice> phones = phonesOf(colleague);
        if (!phones.isEmpty()) {
            Shop shop = shops.findById(shopId).orElseThrow();
            var message = new PushMessage(APP, texts.in(shop.getLanguage(), sentence), path, keptFor);
            phones.forEach(phone -> send(phone, message));
        }
    }

    /** Sessions are asked again: one that has only expired, or was not used for too long, still has its phone. */
    private List<PushDevice> phonesOf(UUID userId) {
        List<PushDevice> phones = devices.findOf(userId);
        if (phones.isEmpty()) {
            return phones;
        }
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
        turns.stop();
    }
}
