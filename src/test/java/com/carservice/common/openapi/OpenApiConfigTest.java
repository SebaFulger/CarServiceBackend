package com.carservice.common.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class OpenApiConfigTest {

    /** As in the jar, where the local profile switches the property on all the same. */
    @Test
    void doesNotLoadWithoutSpringdoc() {
        new ApplicationContextRunner()
                .withUserConfiguration(OpenApiConfig.class)
                .withPropertyValues("springdoc.api-docs.enabled=true")
                .withClassLoader(new FilteredClassLoader("org.springdoc"))
                .run(context -> assertThat(context).doesNotHaveBean(OpenApiConfig.class));
    }
}
