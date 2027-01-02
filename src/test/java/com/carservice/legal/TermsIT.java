package com.carservice.legal;

import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.newShop;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** Accepting the terms, on a server whose texts a lawyer has approved (ADR 0031). */
@IntegrationTest
class TermsIT {

    private static final String VERSION = "2027-02-01";

    @TestConfiguration(proxyBeanMethods = false)
    static class ApprovedTexts {

        @Bean
        @Primary
        LegalTexts approvedTexts() {
            LegalFiles files = mock();
            when(files.read(any(), any()))
                    .thenReturn(LegalFile.parse("version: " + VERSION + "\n# Titlu\nȚine {operator}."));
            var settings = new LegalProperties(
                    "Noi SRL",
                    "1",
                    "J1",
                    "Cluj",
                    "a@b.test",
                    "Server",
                    "Mail",
                    null,
                    null,
                    null,
                    LocalDate.parse(VERSION));
            return new LegalTexts(files, settings, List.of());
        }
    }

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void showsTheTextToAnyone() {
        assertThat(api.get("/legal/TERMS?language=RO").send().expect(200).text())
                .isEqualTo("""
                {"document":"TERMS","version":"2027-02-01","draft":false,"title":"Titlu",\
                "sections":[{"blocks":[{"kind":"PARAGRAPH","text":"Ține Noi SRL."}]}]}""");
        api.get("/legal/TERMS").send().expectError(400, "VALIDATION_FAILED", "language REQUIRED");
        api.get("/legal/IMPRINT?language=RO").send().expectError(400, "VALIDATION_FAILED", "document INVALID_VALUE");
    }

    @Test
    void notesTheTickOfANewShop() {
        String email = newEmail();
        String token = shops.askForShop(email);
        assertThat(api.post("/auth/register/lookup")
                        .json(link(token))
                        .send()
                        .expect(200)
                        .json()
                        .get("termsVersion")
                        .stringValue())
                .isEqualTo(VERSION);

        api.post("/auth/register/confirm")
                .json(with(newShop(token), "acceptedTerms", VERSION))
                .send()
                .expect(204);

        Session owner = shops.signIn(email, TestShops.PASSWORD);
        assertThat(toAccept(owner)).isNull();
        assertThat(jdbc.sql("SELECT version || ' ' || user_id FROM terms_acceptances WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(String.class)
                        .list())
                .containsExactly(VERSION + " " + owner.userId());
    }

    /** The shop is made all the same, and its owner is asked later. */
    @Test
    void notesNothingForAnotherVersion() {
        String email = newEmail();

        api.post("/auth/register/confirm")
                .json(with(newShop(shops.askForShop(email)), "acceptedTerms", "2026-01-01"))
                .send()
                .expect(204);

        assertThat(toAccept(shops.signIn(email, TestShops.PASSWORD))).isEqualTo(VERSION);
    }

    /** At sign-in as well, and never of a colleague who cannot decide. */
    @Test
    void asksOwnersUntilOneOfThemHasAccepted() {
        Session owner = shops.registerOwner();
        Session second = shops.addColleague(owner, "OWNER");
        Session mechanic = shops.addColleague(owner, "MECHANIC");
        Session elsewhere = shops.registerOwner();
        assertThat(toAccept(owner)).isEqualTo(VERSION);
        assertThat(toAccept(second)).isEqualTo(VERSION);
        assertThat(toAccept(mechanic)).isNull();
        assertThat(api.post("/auth/mobile/login")
                        .json(Map.of("email", owner.email(), "password", owner.password()))
                        .send()
                        .expect(200)
                        .json()
                        .get("user")
                        .get("termsToAccept")
                        .stringValue())
                .isEqualTo(VERSION);

        accept(mechanic, VERSION).expectError(403, "FORBIDDEN");
        accept(owner, "2026-01-01").expectError(409, "STALE_VERSION");
        accept(second, VERSION).expect(204);

        assertThat(toAccept(owner)).isNull();
        accept(owner, VERSION).expect(204);
        assertThat(acceptancesOf(owner.shopId())).isEqualTo(1);
        assertThat(toAccept(elsewhere)).isEqualTo(VERSION);
    }

    @Test
    void notesOneOfTwoOwnersAtTheSameMoment() {
        Session owner = shops.registerOwner();
        Session second = shops.addColleague(owner, "OWNER");

        assertThat(Race.between(
                        () -> accept(owner, VERSION),
                        () -> accept(second, VERSION),
                        () -> accept(owner, VERSION),
                        () -> accept(second, VERSION)))
                .allSatisfy(answer -> answer.expect(204));

        assertThat(acceptancesOf(owner.shopId())).isEqualTo(1);
    }

    private ApiResponse accept(Session caller, String version) {
        return api.put("/shop/terms")
                .as(caller)
                .json(Map.of("version", version))
                .send();
    }

    private String toAccept(Session caller) {
        JsonNode version =
                api.get("/users/me").as(caller).send().expect(200).json().get("termsToAccept");
        return version == null ? null : version.stringValue();
    }

    private long acceptancesOf(UUID shop) {
        return jdbc.sql("SELECT count(*) FROM terms_acceptances WHERE shop_id = ?")
                .param(shop)
                .query(Long.class)
                .single();
    }
}
