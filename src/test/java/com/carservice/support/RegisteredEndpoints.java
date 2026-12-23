package com.carservice.support;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Collection;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

/**
 * What the application really answers to, for tests that must have a case for each endpoint. The path is relative to
 * /api/v1. One outside of it keeps its whole path, so nothing is left out quietly.
 */
public final class RegisteredEndpoints {

    private static final String BASE_PATH = "/api/v1";

    private final Collection<RequestMappingInfoHandlerMapping> mappings;

    RegisteredEndpoints(Collection<RequestMappingInfoHandlerMapping> mappings) {
        this.mappings = mappings;
    }

    /** Such as "GET /vehicles/{id}". */
    public SortedSet<String> names() {
        return new TreeSet<>(ids().keySet());
    }

    /** By endpoint, the name of every id a client can put in the path, the query or the body. */
    public SortedMap<String, SortedSet<String>> ids() {
        SortedMap<String, SortedSet<String>> found = new TreeMap<>();
        for (RequestMappingInfoHandlerMapping mapping : mappings) {
            mapping.getHandlerMethods().forEach((info, handler) -> {
                if (!ErrorController.class.isAssignableFrom(handler.getBeanType())) {
                    namesOf(info).forEach(name -> found.put(name, idsOf(handler)));
                }
            });
        }
        return found;
    }

    private static Stream<String> namesOf(RequestMappingInfo info) {
        var methods = info.getMethodsCondition().getMethods();
        // An endpoint that names no method answers to all of them.
        Stream<String> verbs =
                methods.isEmpty() ? Stream.of("ANY") : methods.stream().map(Enum::name);
        return verbs.flatMap(verb -> info.getPatternValues().stream()
                .map(path -> verb + " " + (path.startsWith(BASE_PATH) ? path.substring(BASE_PATH.length()) : path)));
    }

    private static SortedSet<String> idsOf(HandlerMethod handler) {
        Method method = handler.getMethod();
        return Arrays.stream(method.getParameters())
                .flatMap(RegisteredEndpoints::idsIn)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Stream<String> idsIn(Parameter parameter) {
        if (parameter.isAnnotationPresent(RequestBody.class)) {
            return Arrays.stream(parameter.getType().getRecordComponents())
                    .filter(component -> component.getType() == UUID.class)
                    .map(RecordComponent::getName);
        }
        return parameter.getType() == UUID.class ? Stream.of(parameter.getName()) : Stream.empty();
    }
}
