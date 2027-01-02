package com.carservice.shop;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.Download;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.SharedStorage;
import com.carservice.support.ShopRows;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class LogoIT {

    private static final int ONE_MEGABYTE = 1024 * 1024;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
    }

    @Test
    void showsTheLogoWithTheShopUntilItIsRemoved() {
        JsonNode shop = upload("image/png", TestFiles.picture("png", 2000, 100))
                .expect(200)
                .json();

        assertThat(shop.get("version").intValue()).isEqualTo(1);
        Download shown = Download.from(shop.get("logoUrl").stringValue());
        assertThat(shown.status()).isEqualTo(200);
        assertThat(shown.contentType()).isEqualTo("image/png");
        assertThat(sizeOf(shown)).isEqualTo("625 x 31");
        JsonNode changed = api.put("/shop")
                .as(owner)
                .json(Bodies.shopChange(1))
                .send()
                .expect(200)
                .json();
        assertThat(changed.has("logoUrl")).isTrue();
        assertThat(getShop().has("logoUrl")).isTrue();

        removeLogo();
        assertThat(getShop().has("logoUrl")).isFalse();
        List<String> without = rows.of(owner.shopId());
        removeLogo();
        assertThat(rows.of(owner.shopId())).isEqualTo(without);
    }

    @Test
    void deletesTheOneFromBeforeAndLogsOnlyThatItChanged() {
        upload("image/png", TestFiles.png()).expect(200);
        upload("image/jpeg", TestFiles.jpeg()).expect(200);

        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(2);
        assertThat(logoKeys()).hasSize(1).doesNotContainAnyElementsOf(scheduledDeletions());
        assertThat(scheduledDeletions()).hasSize(1);
        JsonNode entries = api.get("/audit-log?action=UPDATED")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items");
        assertThat(entries.valueStream().map(entry -> entry.get("changes").toString()))
                .containsExactly("[{\"field\":\"logo\"}]", "[{\"field\":\"logo\"}]");
    }

    /** A file of the largest size, with what a camera writes into it. */
    @Test
    void storesOnlyASmallPngOfWhateverWasSent() {
        byte[] photo = TestFiles.withExif(TestFiles.picture("jpg", 2000, 2000), "foto Dan Rus, Strada Horea 5");

        Download shown = Download.from(
                upload("image/jpeg", photo).expect(200).json().get("logoUrl").stringValue());

        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(1);
        assertThat(shown.contentType()).isEqualTo("image/png");
        assertThat(sizeOf(shown)).isEqualTo("250 x 250");
        assertThat(new String(shown.content(), StandardCharsets.ISO_8859_1)).doesNotContain("Exif", "Dan Rus");
    }

    /** Its header is fine, so only opening it shows that there is nothing behind it. */
    @Test
    void keepsTheLogoFromBeforeWhenANewOneCannotBeOpened() {
        upload("image/png", TestFiles.png()).expect(200);
        List<String> before = rows.of(owner.shopId());
        byte[] headerOnly = Arrays.copyOf(TestFiles.picture("png", 2000, 2000), 45);

        upload("image/png", headerOnly).expectError(400, "FILE_NOT_ACCEPTED");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(1);
        // More often than there are turns, so none of them is lost.
        for (int i = 0; i < 3; i++) {
            upload("image/png", headerOnly).expectError(400, "FILE_NOT_ACCEPTED");
        }
        upload("image/png", TestFiles.png()).expect(200);
    }

    @Test
    void refusesWhatIsNoLogo() {
        List<String> before = rows.of(owner.shopId());

        upload("image/png", TestFiles.picture("png", 2001, 10)).expectError(400, "FILE_NOT_ACCEPTED");
        upload("image/jpeg", TestFiles.picture("jpg", 10, 2001)).expectError(400, "FILE_NOT_ACCEPTED");
        upload("image/png", TestFiles.text("<svg/>")).expectError(400, "FILE_NOT_ACCEPTED");
        upload("image/png", TestFiles.joined(TestFiles.png(), TestFiles.text("VIRUS")))
                .expectError(400, "FILE_NOT_ACCEPTED");
        upload("application/pdf", TestFiles.pdf()).expectError(415, "UNSUPPORTED_MEDIA_TYPE");
        upload("image/svg+xml", TestFiles.text("<svg/>")).expectError(415, "UNSUPPORTED_MEDIA_TYPE");
        upload("image/jpeg", TestFiles.jpegOf(ONE_MEGABYTE + 1)).expectError(413, "PAYLOAD_TOO_LARGE");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        assertThat(SharedStorage.objectsOf(owner.shopId())).isEmpty();
        upload("image/jpeg", TestFiles.jpegOf(ONE_MEGABYTE)).expect(200);
    }

    /** Each is deleted except the last, so none is forgotten in the storage. */
    @Test
    void keepsOneLogoOfThreeAtOnce() {
        Race.of(3, () -> upload("image/png", TestFiles.png())).forEach(answer -> answer.expect(200));

        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(3);
        assertThat(scheduledDeletions()).hasSize(2).doesNotContainAnyElementsOf(logoKeys());
    }

    @Test
    void changesNothingWhileTheStorageIsSilent() {
        upload("image/png", TestFiles.png()).expect(200);
        List<String> before = rows.of(owner.shopId());

        SharedStorage.whileSilent(() -> {
            upload("image/png", TestFiles.png()).expectError(503, "UPLOADS_UNAVAILABLE");
            assertThat(getShop().has("logoUrl")).isTrue();
        });

        // Except when the picture has to go, in case the storage did get it.
        assertThat(rows.of(owner.shopId()))
                .filteredOn(row -> !row.startsWith("stored_object_deletions"))
                .isEqualTo(before);
    }

    private ApiResponse upload(String contentType, byte[] content) {
        return api.put("/uploads/logo").as(owner).file(contentType, content).send();
    }

    private static String sizeOf(Download logo) {
        try {
            BufferedImage picture = ImageIO.read(new ByteArrayInputStream(logo.content()));
            return picture.getWidth() + " x " + picture.getHeight();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void removeLogo() {
        api.delete("/shop/logo").as(owner).send().expect(204);
    }

    private JsonNode getShop() {
        return api.get("/shop").as(owner).send().expect(200).json();
    }

    private List<String> logoKeys() {
        return jdbc.sql("SELECT logo_key FROM shops WHERE id = ?")
                .param(owner.shopId())
                .query(String.class)
                .list();
    }

    private List<String> scheduledDeletions() {
        return jdbc.sql("SELECT object_key FROM stored_object_deletions WHERE object_key LIKE ? || '/%'")
                .param(owner.shopId().toString())
                .query(String.class)
                .list();
    }
}
