package com.carservice.sms;

import com.carservice.mail.Mailer;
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
