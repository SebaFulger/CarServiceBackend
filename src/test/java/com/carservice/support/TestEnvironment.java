package com.carservice.support;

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
    ApiClient apiClient(Environment environment) {
        return new ApiClient(
                () -> environment.getRequiredProperty("local.server.port", Integer.class),
                () -> environment.getRequiredProperty("local.management.port", Integer.class));
    }

    @Bean
    TestShops testShops(ApiClient api) {
        return new TestShops(api);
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
