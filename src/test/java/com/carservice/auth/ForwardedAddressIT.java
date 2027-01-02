package com.carservice.auth;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.Map;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ValveBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.core.Ordered;
import org.springframework.test.context.TestPropertySource;

/** Whose requests the limits count behind nginx. {@link RateLimitIT} has the default, which ignores the header. */
@IntegrationTest
@TestPropertySource(properties = {"server.forward-headers-strategy=native", "app.rate-limits.sign-ins-per-minute=1"})
class ForwardedAddressIT {

    private static final String NGINX = "172.18.0.5";

    @Autowired
    private ApiClient api;

    @Test
    void countsTheAddressTheProxySaw() {
        signIn(NGINX, "198.51.100.1").expect(400);

        signIn(NGINX, "198.51.100.1").expectError(429, "RATE_LIMITED");
        signIn(NGINX, "198.51.100.2").expect(400);
    }

    /** Should the port ever be reachable from outside, nobody gets a new limit by inventing an address. */
    @Test
    void doesNotBelieveAConnectionFromOutside() {
        signIn("203.0.113.9", "198.51.100.3").expect(400);

        signIn("203.0.113.9", "198.51.100.4").expectError(429, "RATE_LIMITED");
    }

    /** Refused for its empty body, unless the limit comes first. */
    private ApiResponse signIn(String connection, String forwardedFor) {
        return api.post("/auth/login")
                .header(ConnectionsFromAnywhere.HEADER, connection)
                .header("X-Forwarded-For", forwardedFor)
                .json(Map.of())
                .send();
    }

    /** All connections of a test come from this machine. Before Tomcat looks at the address, this replaces it. */
    @TestConfiguration(proxyBeanMethods = false)
    static class ConnectionsFromAnywhere implements WebServerFactoryCustomizer<TomcatServletWebServerFactory>, Ordered {

        static final String HEADER = "Test-Connection";

        @Override
        public int getOrder() {
            return HIGHEST_PRECEDENCE;
        }

        @Override
        public void customize(TomcatServletWebServerFactory factory) {
            factory.addEngineValves(new ValveBase() {
                @Override
                public void invoke(Request request, Response response) throws IOException, ServletException {
                    request.setRemoteAddr(request.getHeader(HEADER));
                    getNext().invoke(request, response);
                }
            });
        }
    }
}
