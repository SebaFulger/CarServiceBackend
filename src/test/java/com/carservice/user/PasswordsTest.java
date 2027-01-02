package com.carservice.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordsTest {

    private final AtomicInteger comparisons = new AtomicInteger();
    private final Passwords passwords = new Passwords(new CountingEncoder(), new BreachedPasswords(switchedOff()));

    @Test
    void recognisesThePasswordBehindItsHash() {
        String hash = passwords.hashNew("cheie-dinamometrică", "password");

        assertThat(hash).doesNotContain("cheie");
        assertThat(passwords.matches("cheie-dinamometrică", hash)).isTrue();
        assertThat(passwords.matches("cheie-dinamometrica", hash)).isFalse();
    }

    @Test
    void refusesALongerPasswordThatStartsWithTheRight72Bytes() {
        String longest = "ș".repeat(36);
        String hash = passwords.hashNew(longest, "password");

        assertThat(passwords.matches(longest, hash)).isTrue();
        assertThat(passwords.matches(longest + "x", hash)).isFalse();
    }

    @Test
    void doesTheSameWorkWithoutAnAccount() {
        assertThat(passwords.matches("cheie-dinamometrica", null)).isFalse();

        assertThat(comparisons).hasValue(1);
    }

    private static BreachedPasswordsProperties switchedOff() {
        return new BreachedPasswordsProperties(false, URI.create("http://localhost"), Duration.ofSeconds(1));
    }

    private class CountingEncoder implements PasswordEncoder {

        /** As weak as BCrypt allows, to keep the test fast. */
        private final PasswordEncoder bcrypt = new BCryptPasswordEncoder(4);

        @Override
        public String encode(CharSequence password) {
            return bcrypt.encode(password);
        }

        @Override
        public boolean matches(CharSequence password, String hash) {
            comparisons.incrementAndGet();
            return bcrypt.matches(password, hash);
        }
    }
}
