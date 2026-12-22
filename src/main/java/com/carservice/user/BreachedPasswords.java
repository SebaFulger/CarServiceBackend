package com.carservice.user;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Asks the Pwned Passwords service whether a password is known to have leaked. Only the first five characters of its
 * SHA-1 leave this server, and hundreds of other leaked passwords share them.
 */
@Component
class BreachedPasswords {

    private static final Logger log = LoggerFactory.getLogger(BreachedPasswords.class);
    private static final int PREFIX = 5;

    private final boolean enabled;
    private final RestClient service;

    BreachedPasswords(BreachedPasswordsProperties properties) {
        var http = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(properties.timeout()).build());
        http.setReadTimeout(properties.timeout());
        this.enabled = properties.enabled();
        this.service = RestClient.builder()
                .baseUrl(properties.url())
                .requestFactory(http)
                .build();
    }

    /** False as well if the service cannot be reached: people must still be able to register. */
    boolean contain(String password) {
        return enabled && isListed(sha1(password));
    }

    private boolean isListed(String hash) {
        try {
            String sameStart = service.get()
                    .uri("/range/{prefix}", hash.substring(0, PREFIX))
                    .retrieve()
                    .body(String.class);
            return sameStart != null && sameStart.lines().anyMatch(line -> line.startsWith(hash.substring(PREFIX)));
        } catch (RestClientException e) {
            // Not the exception itself: its message has the address, and with it the start of the hash.
            log.warn(
                    "Accepted a password without the breach check, {}",
                    e.getClass().getSimpleName());
            return false;
        }
    }

    private static String sha1(String password) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(password.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
