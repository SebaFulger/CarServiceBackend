package com.carservice.sms;

import com.carservice.legal.Processor;
import com.carservice.legal.UsedProcessors;
import com.carservice.mail.Mailer;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class SmsConfig {

    private static final String PROVIDER = "app.sms.provider";

    @Bean
    @ConditionalOnProperty(name = PROVIDER, havingValue = SmsProperties.SMSAPI)
    SmsGateway smsApi(SmsProperties settings, JsonMapper json) {
        return new SmsApi(settings, json);
    }

    /** The stand-in hands nothing to anybody. */
    @Bean
    UsedProcessors smsProcessor(SmsProperties settings) {
        return () -> settings.provider().equals(SmsProperties.SMSAPI) ? Set.of(Processor.SMS) : Set.of();
    }

    /** Never on a server: customers would get nothing, and their shops would read that they did. */
    @Bean
    @ConditionalOnProperty(name = PROVIDER, havingValue = SmsProperties.MAIL)
    SmsGateway smsByEmail(Mailer mailer, @Value("${app.mail.secure}") boolean mailIsReal) {
        if (mailIsReal) {
            throw new IllegalStateException(
                    "APP_SMS_PROVIDER can be mail only where APP_MAIL_SECURE is false, see README.md");
        }
        return new SmsByEmail(mailer);
    }
}
