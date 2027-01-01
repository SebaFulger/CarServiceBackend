package com.carservice.support;

import com.carservice.mail.Postman;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
class TestEnvironment {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return SharedPostgres.SERVER;
    }

    @Bean
    @Primary
    TestClock testClock() {
        return new TestClock();
    }

    @Bean
    LeakedPasswordService leakedPasswordService() {
        return new LeakedPasswordService();
    }

    @Bean
    DynamicPropertyRegistrar leakedPasswordServiceAddress(LeakedPasswordService service) {
        return registry -> registry.add("app.breached-passwords.url", service::url);
    }

    @Bean
    DynamicPropertyRegistrar storageAddress() {
        return registry ->
                SharedStorage.settings().forEach((name, value) -> registry.add("app.storage." + name, () -> value));
    }

    @Bean
    FakeClamd fakeClamd() {
        return new FakeClamd();
    }

    @Bean
    DynamicPropertyRegistrar scannerAddress(FakeClamd clamd) {
        return registry -> registry.add("app.scanner-port", clamd::port);
    }

    @Bean
    PushServer pushServer() {
        return new PushServer();
    }

    @Bean
    DynamicPropertyRegistrar pushServerAddress(PushServer server) {
        return registry -> server.settings().forEach((name, value) -> registry.add("app.push." + name, () -> value));
    }

    @Bean
    SmsServer smsServer() {
        return new SmsServer();
    }

    @Bean
    DynamicPropertyRegistrar smsServerAddress(SmsServer server) {
        return registry -> registry.add("app.sms.url", server::url);
    }

    @Bean
    ApiClient apiClient(Environment environment) {
        return new ApiClient(
                () -> environment.getRequiredProperty("local.server.port", Integer.class),
                () -> environment.getRequiredProperty("local.management.port", Integer.class));
    }

    @Bean
    MailServer mailServer() {
        return new MailServer();
    }

    @Bean
    DynamicPropertyRegistrar mailServerAddress(MailServer server) {
        return registry -> registry.add("spring.mail.port", server::port);
    }

    @Bean
    Mailbox mailbox(MailServer server, Postman postman) {
        return new Mailbox(server, postman::deliver);
    }

    @Bean
    TestShops testShops(ApiClient api, Mailbox mailbox) {
        return new TestShops(api, mailbox);
    }

    @Bean
    TestAdmins testAdmins(ApiClient api, JdbcClient jdbc) {
        return new TestAdmins(api, jdbc);
    }

    @Bean
    ShopRows shopRows(JdbcClient jdbc) {
        return new ShopRows(jdbc);
    }

    @Bean
    RowQueue rowQueue(DataSource dataSource) {
        return new RowQueue(dataSource);
    }

    @Bean
    RegisteredEndpoints registeredEndpoints(ObjectProvider<RequestMappingInfoHandlerMapping> mappings) {
        return new RegisteredEndpoints(mappings.stream().toList());
    }
}
