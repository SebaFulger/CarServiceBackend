package com.carservice.common.openapi;

import com.carservice.common.error.ApiError;
import com.carservice.common.web.SentFile;
import com.carservice.common.web.StandardFormats;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.BinarySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.method.HandlerMethod;

/**
 * Adds to the generated document what springdoc cannot see in the code. ContractIT compares the result with
 * openapi.yaml. Only the local profile switches the document and Swagger UI on, and the jar has no springdoc at all.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(OpenApiCustomizer.class)
@ConditionalOnProperty("springdoc.api-docs.enabled")
class OpenApiConfig {

    private static final String BASE_PATH = "/api/v1";
    private static final String BEARER = "bearerAuth";
    private static final String REFRESH_COOKIE = "refreshCookie";
    private static final String CSRF_TOKEN = "csrfToken";
    private static final String ADMIN_TOKEN = "adminToken";
    private static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";

    /** Found with the operations, which come before the schemas. */
    private final Set<Class<?>> writtenByHand = ConcurrentHashMap.newKeySet();

    static {
        // Spring Security hands it to the controller, no client sends it as a parameter.
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(CsrfToken.class);
        // Springdoc describes a time of day as an object with nanoseconds.
        SpringDocUtils.getConfig().replaceWithSchema(LocalTime.class, new StringSchema().pattern(StandardFormats.TIME));
        SpringDocUtils.getConfig()
                .replaceWithSchema(YearMonth.class, new StringSchema().pattern("^[0-9]{4}-[0-9]{2}$"));
    }

    /** The API itself refuses every path outside its own. */
    @Bean
    @Order(1)
    SecurityFilterChain documentation(HttpSecurity http) {
        return http.securityMatcher("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .build();
    }

    @Bean
    OpenAPI description() {
        return new OpenAPI()
                .info(new Info().title("CarService API").version("1.0"))
                .addServersItem(new Server().url(BASE_PATH))
                .addSecurityItem(new SecurityRequirement().addList(BEARER))
                .components(new Components()
                        .addSecuritySchemes(
                                BEARER,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT"))
                        .addSecuritySchemes(
                                ADMIN_TOKEN,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer"))
                        .addSecuritySchemes(REFRESH_COOKIE, apiKey(SecurityScheme.In.COOKIE, "refresh_token"))
                        .addSecuritySchemes(CSRF_TOKEN, apiKey(SecurityScheme.In.HEADER, "X-XSRF-TOKEN")));
    }

    @Bean
    RecordRules recordRules() {
        return new RecordRules();
    }

    @Bean
    OpenApiCustomizer basePathInServers() {
        return api -> {
            Paths paths = new Paths();
            api.getPaths().forEach((path, item) -> paths.addPathItem(path.substring(BASE_PATH.length()), item));
            api.setPaths(paths);
        };
    }

    /** Of the errors, and of answers that no return type names. */
    @Bean
    OpenApiCustomizer schemas() {
        return api -> Stream.concat(Stream.of(ApiError.class), writtenByHand.stream())
                .flatMap(type -> ModelConverters.getInstance(true)
                        .resolveAsResolvedSchema(new AnnotatedType(type).resolveAsRef(true))
                        .referencedSchemas
                        .entrySet()
                        .stream())
                .forEach(schema -> api.getComponents().addSchemas(schema.getKey(), schema.getValue()));
    }

    @Bean
    OperationCustomizer errorsAndSecurity() {
        return (operation, handler) -> {
            Refuses refuses = handler.getMethodAnnotation(Refuses.class);
            if (refuses != null) {
                Arrays.stream(refuses.value())
                        .mapToObj(HttpStatus::valueOf)
                        .forEach(status -> operation
                                .getResponses()
                                .addApiResponse(String.valueOf(status.value()), error(status.getReasonPhrase())));
            }
            operation.getResponses().setDefault(error("Any other error"));
            AnswersWith answer = handler.getMethodAnnotation(AnswersWith.class);
            if (answer != null) {
                writtenByHand.add(answer.value());
                operation
                        .getResponses()
                        .get("200")
                        .content(jsonOf(answer.value().getSimpleName()));
                if (answer.unlessKnown()) {
                    operation.getResponses().addApiResponse("304", new ApiResponse().description("Not modified"));
                }
            }
            if (answersWithAFile(handler)) {
                operation.getResponses().get("200").content(filesOf(producedBy(handler)));
            }
            if (takesAFile(handler)) {
                operation.setRequestBody(new RequestBody()
                        .required(true)
                        .content(filesOf(handler.getMethodAnnotation(RequestMapping.class)
                                .consumes())));
            }
            if (readsTheRefreshCookie(handler)) {
                operation.getParameters().removeIf(parameter -> "cookie".equals(parameter.getIn()));
                operation.setSecurity(List.of(
                        new SecurityRequirement().addList(REFRESH_COOKIE).addList(CSRF_TOKEN)));
            } else if (handler.hasMethodAnnotation(PermitAll.class)) {
                operation.setSecurity(List.of());
            } else if (handler.hasMethodAnnotation(RolesAllowed.class)
                    && List.of(handler.getMethodAnnotation(RolesAllowed.class).value())
                            .contains(PLATFORM_ADMIN)) {
                operation.setSecurity(List.of(new SecurityRequirement().addList(ADMIN_TOKEN)));
            }
            return operation;
        };
    }

    private static boolean readsTheRefreshCookie(HandlerMethod handler) {
        return Arrays.stream(handler.getMethodParameters())
                .anyMatch(parameter -> parameter.hasParameterAnnotation(CookieValue.class));
    }

    /** It comes as a request attribute, which springdoc leaves out. */
    private static boolean takesAFile(HandlerMethod handler) {
        return Arrays.stream(handler.getMethodParameters())
                .anyMatch(parameter -> parameter.getParameterType() == SentFile.class);
    }

    /** Springdoc describes bytes as text in Base64, and nothing at all that is written while it is made. */
    private static boolean answersWithAFile(HandlerMethod handler) {
        return !Arrays.asList(producedBy(handler)).contains("application/json");
    }

    private static String[] producedBy(HandlerMethod handler) {
        String[] ofMethod = handler.getMethodAnnotation(RequestMapping.class).produces();
        return ofMethod.length > 0
                ? ofMethod
                : AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), RequestMapping.class)
                        .produces();
    }

    private static Content filesOf(String[] types) {
        var content = new Content();
        for (String type : types) {
            content.addMediaType(type, new MediaType().schema(new BinarySchema()));
        }
        return content;
    }

    private static SecurityScheme apiKey(SecurityScheme.In place, String name) {
        return new SecurityScheme().type(SecurityScheme.Type.APIKEY).in(place).name(name);
    }

    private static ApiResponse error(String description) {
        return new ApiResponse().description(description).content(jsonOf("ApiError"));
    }

    private static Content jsonOf(String schema) {
        Schema<?> body = new Schema<>().$ref("#/components/schemas/" + schema);
        return new Content().addMediaType("application/json", new MediaType().schema(body));
    }
}
