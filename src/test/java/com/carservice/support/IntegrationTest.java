package com.carservice.support;

import com.carservice.mail.Postman;
import com.carservice.message.Messenger;
import com.carservice.storage.StorageCleaner;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Runs a test against the whole application on a random port, with PostgreSQL behind it. Every class with only this
 * annotation shares one running application, so create your own shops and never count on an empty database.
 *
 * <p>Inject {@link TestShops} for signed-in users, {@link ApiClient} for requests, {@link TestClock} for the time.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({TestEnvironment.class, Postman.class, Messenger.class, StorageCleaner.class})
@ExtendWith(FailuresNameTheirCase.class)
public @interface IntegrationTest {}
