package com.carservice.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.IntegrationTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** In Java and in the database, because limits ask one and compare with the other. */
@IntegrationTest
class MailboxKeyIT {

    @Autowired
    private JdbcClient jdbc;

    @ParameterizedTest
    @CsvSource({
        "ana.pop@gmail.com, anapop@gmail.com",
        "anapop@gmail.com, anapop@gmail.com",
        "a.n.a.pop@googlemail.com, anapop@gmail.com",
        "Ana.Pop+Service@GoogleMail.com, anapop@gmail.com",
        "ana.pop+a+b@gmail.com, anapop@gmail.com",
        // Elsewhere a dot can make another mailbox
        "ana.pop@nord.test, ana.pop@nord.test",
        "ANA.POP+itp@Nord.test, ana.pop@nord.test",
        "ana@mail.gmail.com, ana@mail.gmail.com",
        // Nothing would be left
        "+ana@nord.test, +ana@nord.test",
        "+ana+b@nord.test, +ana@nord.test",
        "++ana@nord.test, +@nord.test",
        // No address
        "+40744123456, +40744123456",
        "Ana+b, Ana+b",
        "A+b@c@d.test, A+b@c@d.test",
        "@Nord.test, @Nord.test",
        "Ana+b@, Ana+b@"
    })
    void isTheSameForEverySpelling(String address, String key) {
        assertThat(MailboxKey.of(address)).isEqualTo(key);
        assertThat(jdbc.sql("SELECT mailbox_key(?)")
                        .param(address)
                        .query(String.class)
                        .single())
                .isEqualTo(key);
    }
}
