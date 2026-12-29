package com.carservice.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * An OpenAPI document as one line per fact, such as "GET /vehicles, query q: maxLength" = "100". What never reaches
 * the wire is left out (ADR 0005): names of schemas, descriptions, examples, tags, and a minimum of no letters or items.
 */
public final class ApiDescription {

    private static final Set<String> NOT_ON_THE_WIRE = Set.of("description", "example", "examples", "title");

    private static final Set<String> FROM_NOTHING = Set.of("minLength", "minItems");

    private final Map<String, Object> document;
    private final SortedMap<String, String> facts = new TreeMap<>();

    private ApiDescription(Map<String, Object> document) {
        this.document = document;
        facts.put(
                "servers",
                list(document, "servers").stream()
                        .map(this::map)
                        .map(server -> server.get("url"))
                        .toList()
                        .toString());
        map(map(document.get("components")).get("securitySchemes"))
                .forEach((name, scheme) -> addAll("security scheme " + name, map(scheme)));
        map(document.get("paths")).forEach((path, item) -> addPath(path, map(item)));
    }

    /** The facts of openapi.yaml. */
    public static SortedMap<String, String> contract() {
        try {
            return facts(Files.readString(Path.of("openapi.yaml")));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reads YAML and, since JSON is a part of it, JSON. */
    public static SortedMap<String, String> facts(String document) {
        Map<String, Object> content = new Yaml(new SafeConstructor(new LoaderOptions())).load(document);
        return new ApiDescription(content).facts;
    }

    private void addPath(String path, Map<String, Object> item) {
        item.forEach((method, operation) -> {
            if (!method.equals("parameters")) {
                addOperation(method.toUpperCase() + " " + path, map(operation), list(item, "parameters"));
            }
        });
    }

    private void addOperation(String name, Map<String, Object> operation, List<?> sharedParameters) {
        facts.put(name + ": operationId", operation.get("operationId").toString());
        facts.put(name + ": security", security(operation));
        List<Object> parameters = new ArrayList<>(sharedParameters);
        parameters.addAll(list(operation, "parameters"));
        for (Object each : parameters) {
            Map<String, Object> parameter = map(each);
            String place = name + ", " + parameter.get("in") + " " + parameter.get("name");
            facts.put(place + ": required", String.valueOf(parameter.getOrDefault("required", false)));
            addSchema(place, map(parameter.get("schema")));
        }
        if (operation.containsKey("requestBody")) {
            Map<String, Object> body = map(operation.get("requestBody"));
            facts.put(name + ", body: required", String.valueOf(body.getOrDefault("required", false)));
            addContent(name + ", body", body);
        }
        map(operation.get("responses")).forEach((status, response) -> {
            facts.put(name + ", " + status, "answers");
            addContent(name + ", " + status, map(response));
        });
    }

    private void addContent(String place, Map<String, Object> bodyOrResponse) {
        map(bodyOrResponse.get("content"))
                .forEach((type, content) ->
                        addSchema(place + " " + type, map(map(content).get("schema"))));
    }

    private void addSchema(String place, Map<String, Object> schema) {
        schema.forEach((keyword, value) -> {
            switch (keyword) {
                case "properties" ->
                    map(value).forEach((property, inner) -> addSchema(place + " ." + property, map(inner)));
                case "items" -> addSchema(place + " []", map(value));
                case "required" ->
                    list(schema, "required")
                            .forEach(property -> facts.put(place + " ." + property + ": required", "true"));
                default -> addFact(place, keyword, value);
            }
        });
    }

    private void addAll(String place, Map<String, Object> facts) {
        facts.forEach((keyword, value) -> addFact(place, keyword, value));
    }

    private void addFact(String place, String keyword, Object value) {
        String text = value instanceof Number ? plain(value) : value.toString();
        boolean saysNothing = NOT_ON_THE_WIRE.contains(keyword) || FROM_NOTHING.contains(keyword) && text.equals("0");
        if (!saysNothing) {
            facts.put(place + ": " + keyword, text);
        }
    }

    private String security(Map<String, Object> operation) {
        List<?> alternatives =
                operation.containsKey("security") ? list(operation, "security") : list(document, "security");
        return alternatives.stream()
                .map(needed -> new TreeSet<>(map(needed).keySet()))
                .toList()
                .toString();
    }

    private static String plain(Object number) {
        return new BigDecimal(number.toString()).stripTrailingZeros().toPlainString();
    }

    private List<?> list(Map<String, Object> node, String key) {
        return (List<?>) node.getOrDefault(key, List.of());
    }

    /** Follows a reference. Keywords next to it add to what it points at. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object node) {
        if (node == null) {
            return Map.of();
        }
        Map<String, Object> map = (Map<String, Object>) node;
        if (!(map.get("$ref") instanceof String reference)) {
            return map;
        }
        Object target = document;
        for (String step : reference.substring(2).split("/")) {
            target = ((Map<String, Object>) target).get(step);
        }
        Map<String, Object> merged = new LinkedHashMap<>(map(target));
        merged.putAll(map);
        merged.remove("$ref");
        return merged;
    }
}
