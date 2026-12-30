package com.carservice.erasure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.erasure.Erasures.ReturnedCustomer;
import com.carservice.erasure.Erasures.ReturnedUser;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class ErasureJobTest {

    private final Erasures erasures = mock();
    private final CustomerErasingService customers = mock();
    private final AccountErasingService accounts = mock();
    private final ErasureJob job = new ErasureJob(erasures, customers, accounts);

    @Test
    void goesOnWithTheRestWhenOneCannotBeErased(CapturedOutput output) {
        UUID broken = UUID.randomUUID();
        UUID next = UUID.randomUUID();
        var brokenCustomer = new ReturnedCustomer(next, UUID.randomUUID());
        var nextCustomer = new ReturnedCustomer(next, UUID.randomUUID());
        when(erasures.findShopsToPurge()).thenReturn(List.of(broken, next));
        when(erasures.findReturnedCustomers()).thenReturn(List.of(brokenCustomer, nextCustomer));
        when(erasures.purgeShop(broken)).thenThrow(new IllegalStateException("The connection is gone"));
        when(erasures.purgeShop(next)).thenReturn(true);
        when(customers.eraseAgain(next, brokenCustomer.id())).thenThrow(new IllegalStateException());
        var brokenUser = new ReturnedUser(next, UUID.randomUUID());
        var nextUser = new ReturnedUser(next, UUID.randomUUID());
        when(erasures.findReturnedUsers()).thenReturn(List.of(brokenUser, nextUser));
        when(accounts.eraseAgain(next, brokenUser.id())).thenThrow(new IllegalStateException());

        job.eraseDue();

        verify(customers).eraseAgain(next, nextCustomer.id());
        verify(accounts).eraseAgain(next, nextUser.id());
        assertThat(output)
                .contains("Could not erase shop " + broken, "Erased shop " + next)
                .contains("Could not erase customer " + brokenCustomer.id())
                // Another instance was faster.
                .doesNotContain("Erased customer");
    }
}
