package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiDescription;
import com.carservice.support.IntegrationTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** Compares what the code does with what openapi.yaml promises. A failure lists every difference on its own line. */
@IntegrationTest
@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
class ContractIT {

    @Autowired
    private ApiClient api;

    @Test
    void doesWhatTheContractPromises() throws IOException {
        Map<String, String> contract = ApiDescription.facts(Files.readString(Path.of("openapi.yaml")));
        Map<String, String> code = ApiDescription.facts(
                api.outsideTheApi("GET", "/v3/api-docs").send().expect(200).text());

        assertThat(contract).hasSizeGreaterThan(1000);
        assertThat(String.join("\n", differences(contract, code))).isEmpty();
    }

    private static List<String> differences(Map<String, String> contract, Map<String, String> code) {
        var places = new TreeSet<>(contract.keySet());
        places.addAll(code.keySet());
        List<String> differences = new ArrayList<>();
        for (String place : places) {
            String promised = contract.getOrDefault(place, "nothing");
            String actual = code.getOrDefault(place, "nothing");
            if (!promised.equals(actual)) {
                differences.add(place + "\n    contract: " + promised + "\n    code:     " + actual);
            }
        }
        return differences;
    }
}
