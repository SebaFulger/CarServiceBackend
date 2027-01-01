package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.erasure.ShopClosingService;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ShopClosureServiceTest {

    private static final Instant ERASED_AFTER = Instant.parse("2027-01-29T12:00:00Z");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final CloseShopRequest REQUEST = new CloseShopRequest("current");

    private final CurrentPassword currentPassword = mock();
    private final ShopClosingService closing = mock();
    private final ShopClosureService service = new ShopClosureService(currentPassword, closing);

    @Test
    void closesTheShopOnceThePasswordIsProven() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword")).thenReturn("hash");
        when(closing.close(ME, "hash")).thenReturn(Optional.of(ERASED_AFTER));

        assertThat(service.close(ME, REQUEST)).isEqualTo(new ShopClosureResponse(ERASED_AFTER));
    }

    @Test
    void closesNothingAfterAWrongPassword() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword"))
                .thenThrow(CurrentPassword.wrong("currentPassword"));

        assertRefused();

        verifyNoInteractions(closing);
    }

    @Test
    void refusesWhenThePasswordChangedInTheMeantime() {
        when(currentPassword.prove(ME.userId(), "current", "currentPassword")).thenReturn("hash");
        when(closing.close(ME, "hash")).thenReturn(Optional.empty());

        assertRefused();
    }

    private void assertRefused() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.close(ME, REQUEST))
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("currentPassword", FieldErrorCode.INCORRECT_PASSWORD)));
    }
}
