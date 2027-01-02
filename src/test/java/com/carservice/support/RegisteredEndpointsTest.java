package com.carservice.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.carservice.tenancy.SignedInUser;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class RegisteredEndpointsTest {

    @Test
    void findsAnIdWhereverTheBodyHoldsIt() {
        assertThat(idsOf("order")).containsExactly("customer.id", "lines.partId", "vehicleId", "watcherIds");
        assertThat(idsOf("batch")).containsExactly("lines.partId");
    }

    @Test
    void findsAnIdInThePathTheQueryAndAFilter() {
        assertThat(idsOf("search")).containsExactly("id", "mechanicIds", "vehicleId");
    }

    @Test
    void leavesOutWhatTheServerKnowsByItself() {
        assertThat(idsOf("signedIn")).isEmpty();
    }

    /** Without the annotation, Spring fills it from the query, and anyone could name a shop. */
    @Test
    void findsTheIdsOfAUserWhoIsNotTakenFromTheSession() {
        assertThat(idsOf("claimed")).containsExactly("sessionId", "shopId", "userId");
    }

    @Test
    void failsWhereItCannotLook() {
        assertThatExceptionOfType(AssertionError.class)
                .isThrownBy(() -> idsOf("anything"))
                .withMessageContaining("java.lang.Object changes")
                .withMessageContaining("Samples#anything");
    }

    private record Order(UUID vehicleId, List<Line> lines, Customer customer, Set<UUID> watcherIds) {}

    private record Line(UUID partId, BigDecimal price) {}

    private record Customer(UUID id, String name) {}

    private record Filter(String text, UUID vehicleId, LocalDate from) {}

    private static class Samples {

        void order(@RequestBody Order order) {}

        void batch(@RequestBody List<Line> lines) {}

        void search(@PathVariable UUID id, @RequestParam List<UUID> mechanicIds, Filter filter, Integer page) {}

        void signedIn(@AuthenticationPrincipal SignedInUser me, HttpServletResponse response) {}

        void claimed(SignedInUser me) {}

        void anything(@RequestBody Map<String, Object> changes) {}
    }

    private static Set<String> idsOf(String sample) {
        Method method = Arrays.stream(Samples.class.getDeclaredMethods())
                .filter(each -> each.getName().equals(sample))
                .findFirst()
                .orElseThrow();
        var mapping = new RequestMappingHandlerMapping();
        var info = RequestMappingInfo.paths("/api/v1/sample")
                .methods(RequestMethod.POST)
                .build();
        mapping.registerMapping(info, new Samples(), method);
        return new RegisteredEndpoints(List.of(mapping)).ids().get("POST /sample");
    }
}
