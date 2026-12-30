package com.carservice.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.PdfFile;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.SharedStorage;
import com.carservice.support.ShopRows;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** The reader is slow on purpose, so no file has to be. */
@IntegrationTest
class SlowLogoIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @MockitoSpyBean
    private LogoPainter painter;

    @Test
    void holdsUpOtherLogosAndNothingElse() throws Exception {
        Session one = shops.registerOwner();
        Session two = shops.registerOwner();
        Session third = shops.registerOwner();
        upload(one).expect(200);
        upload(third).expect(200);
        UUID car = shops.addVehicle(third);
        List<String> before = rows.of(one.shopId());
        var reading = new CountDownLatch(2);
        var stop = new CountDownLatch(1);
        var opened = new AtomicInteger();
        // The first two never look whether they should stop.
        doAnswer(call -> {
                    if (opened.incrementAndGet() > 2) {
                        return call.callRealMethod();
                    }
                    reading.countDown();
                    awaitWhateverHappens(stop);
                    return call.callRealMethod();
                })
                .when(painter)
                .redraw(any(), any(), any());

        Instant start = Instant.now();
        List<ApiResponse> slow = Race.between(() -> upload(one), () -> upload(two));

        slow.forEach(answer -> answer.expectError(400, "FILE_NOT_ACCEPTED"));
        assertThat(Duration.between(start, Instant.now())).isBetween(Duration.ofSeconds(3), Duration.ofSeconds(8));
        assertThat(reading.getCount()).isZero();
        assertThat(rows.of(one.shopId())).isEqualTo(before);
        assertThat(SharedStorage.objectsOf(two.shopId())).isEmpty();
        // Both are still reading, so there is no turn.
        ApiResponse refused = upload(third).expectError(429, "RATE_LIMITED");
        assertThat(refused.header("Retry-After")).isEqualTo("10");
        // PDFs have turns of their own, and the logo from before.
        Race.of(2, () -> api.get("/vehicles/" + car + "/report.pdf").as(third).send())
                .forEach(pdf -> assertThat(PdfFile.of(pdf.expect(200).content()).pictures())
                        .isOne());

        stop.countDown();
        upload(third).expect(200);
        upload(one).expect(200);
    }

    private ApiResponse upload(Session owner) {
        return api.put("/uploads/logo")
                .as(owner)
                .file("image/png", TestFiles.png())
                .send();
    }

    private static void awaitWhateverHappens(CountDownLatch stop) {
        while (true) {
            try {
                stop.await();
                return;
            } catch (InterruptedException e) {
                // Like a reader that does not notice.
            }
        }
    }
}
