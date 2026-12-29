package com.carservice.support;

import com.carservice.common.web.SentFile;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.Collection;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.BeanUtils;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.core.ResolvableType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

/**
 * What the application really answers to, for tests that must have a case for each endpoint. The path is relative to
 * /api/v1. One outside of it keeps its whole path, so nothing is left out quietly.
 */
public final class RegisteredEndpoints {

    private static final String BASE_PATH = "/api/v1";
    /** Or without any id in it, such as a file. */
    private static final Set<Class<?>> FROM_THE_SERVER =
            Set.of(CsrfToken.class, HttpServletResponse.class, SentFile.class);

    private final Collection<RequestMappingInfoHandlerMapping> mappings;

    RegisteredEndpoints(Collection<RequestMappingInfoHandlerMapping> mappings) {
        this.mappings = mappings;
    }

    /** Such as "GET /vehicles/{id}". */
    public SortedSet<String> names() {
        return new TreeSet<>(ids().keySet());
    }

    /**
     * By endpoint, the name of every id a client can put in the path, the query or the body, such as "vehicleId" or
     * "lines.partId". Fails on a type it cannot look into, so that no id is missed quietly.
     */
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
        return Arrays.stream(handler.getMethod().getParameters())
                .filter(RegisteredEndpoints::comesFromTheClient)
                .flatMap(parameter -> {
                    var type = ResolvableType.forType(parameter.getParameterizedType());
                    return idsIn(type, type.toClass().isRecord() ? "" : parameter.getName(), handler);
                })
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static boolean comesFromTheClient(Parameter parameter) {
        return !parameter.isAnnotationPresent(AuthenticationPrincipal.class)
                && !FROM_THE_SERVER.contains(parameter.getType());
    }

    private static Stream<String> idsIn(ResolvableType type, String name, HandlerMethod handler) {
        Class<?> raw = type.toClass();
        if (raw == UUID.class) {
            return Stream.of(name);
        }
        if (BeanUtils.isSimpleValueType(raw)) {
            return Stream.empty();
        }
        if (raw.isRecord()) {
            String prefix = name.isEmpty() ? "" : name + ".";
            return Arrays.stream(raw.getRecordComponents())
                    .flatMap(component -> idsIn(
                            ResolvableType.forType(component.getGenericType(), type),
                            prefix + component.getName(),
                            handler));
        }
        if (type.hasGenerics()) {
            return Arrays.stream(type.getGenerics()).flatMap(inner -> idsIn(inner, name, handler));
        }
        throw new AssertionError("Cannot tell which ids fit into %s %s of %s".formatted(type, name, handler));
    }
}
