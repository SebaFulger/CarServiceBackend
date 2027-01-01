package com.carservice.push;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Which platforms get messages: the ones that there are keys for. */
@Configuration(proxyBeanMethods = false)
class PushConfig {

    private static final Logger log = LoggerFactory.getLogger(PushConfig.class);

    @Bean
    List<PushService> pushServices(PushProperties settings, JsonMapper json, Clock clock) {
        var http = new PushHttp(json, settings.timeout());
        List<PushService> services = new ArrayList<>();
        if (settings.apns().isConfigured()) {
            services.add(new ApnsPushService(settings.apns(), http, json, clock));
        }
        if (settings.fcm().isConfigured()) {
            services.add(new FcmPushService(settings.fcm(), http, json, clock));
        }
        log.info(
                "Messages go to phones of {}",
                services.isEmpty()
                        ? "nobody"
                        : services.stream().map(PushService::platform).toList());
        return services;
    }
}
