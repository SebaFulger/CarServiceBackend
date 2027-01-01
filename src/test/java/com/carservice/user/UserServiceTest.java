package com.carservice.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.test.util.ReflectionTestUtils;

class UserServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final UUID COLLEAGUE = UUID.randomUUID();
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);

    private final UserRepository users = mock();
    private final ShopRepository shops = mock();
    private final InvitationService invitations = mock();
    private final EmailQueue emails = mock();
    private final List<Object> events = new ArrayList<>();
    private final UserService service = new UserService(
            users, shops, mock(), invitations, emails, mock(), events::add, Clock.fixed(NOW, ZoneOffset.UTC));

    private final User colleague = new User("vlad@nord.test", "Vlad Câmpean", "hash", Role.OWNER);

    @BeforeEach
    void storeColleague() {
        ReflectionTestUtils.setField(colleague, "id", COLLEAGUE);
        ReflectionTestUtils.setField(colleague, "version", 3);
        when(shops.findAndLock(ME.shopId()))
                .thenReturn(Optional.of(new Shop(ME.shopId(), "Atelier Nord", Language.RO)));
        when(users.findAndLock(COLLEAGUE)).thenReturn(Optional.of(colleague));
        when(users.countActiveOwners()).thenReturn(1L);
    }

    @Test
    void announcesThatADeactivatedColleagueLostAccess() {
        service.update(ME, COLLEAGUE, new UpdateUserRequest("Vlad Câmpean", Role.OWNER, false, 3));

        assertThat(events).containsExactly(new UserLostAccess(COLLEAGUE));
        // Their open links end, so the next one must not be dropped as one too many.
        verify(emails).forgetSentTo("vlad@nord.test");
    }

    @Test
    void announcesThatARemovedColleagueLostAccess() {
        service.remove(ME, COLLEAGUE);

        assertThat(events).containsExactly(new UserLostAccess(COLLEAGUE));
        assertThat(ReflectionTestUtils.getField(colleague, "deletedAt")).isEqualTo(NOW);
    }

    @Test
    void keepsTheSessionsOfAColleagueWhoOnlyGetsANewRole() {
        service.update(ME, COLLEAGUE, new UpdateUserRequest("Vlad Câmpean", Role.MECHANIC, true, 3));
        assertThat(events).isEmpty();

        service.update(ME, COLLEAGUE, new UpdateUserRequest("Vlad Câmpean", Role.READ_ONLY, true, 3));

        assertThat(events).containsExactly(new UserCannotBeBooked(COLLEAGUE));
        assertThat(colleague.getRole()).isEqualTo(Role.READ_ONLY);
    }

    /** Otherwise they could come back through an invitation to themselves. */
    @Test
    void endsTheInvitationsOfWhoeverIsNoLongerAnActiveOwner() {
        service.update(ME, COLLEAGUE, new UpdateUserRequest("Vlad", Role.OWNER, true, 3));
        verify(invitations, never()).withdrawAllBy(any(), any());

        service.update(ME, COLLEAGUE, new UpdateUserRequest("Vlad", Role.MECHANIC, true, 3));
        service.update(ME, COLLEAGUE, new UpdateUserRequest("Vlad", Role.OWNER, false, 3));
        service.remove(ME, COLLEAGUE);

        verify(invitations, times(3)).withdrawAllBy(COLLEAGUE, ME);
    }

    @Test
    void refusesToLeaveTheShopWithoutAnActiveOwner() {
        when(users.countActiveOwners()).thenReturn(0L);

        assertRefused(
                ErrorCode.LAST_OWNER,
                () -> service.update(ME, COLLEAGUE, new UpdateUserRequest("Vlad", Role.MECHANIC, true, 3)));
        assertRefused(ErrorCode.LAST_OWNER, () -> service.remove(ME, COLLEAGUE));
        assertThat(events).isEmpty();
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        assertRefused(
                ErrorCode.STALE_VERSION,
                () -> service.update(ME, COLLEAGUE, new UpdateUserRequest("Vlad", Role.MECHANIC, true, 2)));
        assertThat(colleague.getRole()).isEqualTo(Role.OWNER);
    }

    @Test
    void doesNotFindSomeoneWhoIsNotInTheShop() {
        UUID stranger = UUID.randomUUID();
        when(users.find(any())).thenReturn(Optional.empty());

        assertRefused(ErrorCode.USER_NOT_FOUND, () -> service.get(stranger));
        assertRefused(ErrorCode.USER_NOT_FOUND, () -> service.remove(ME, stranger));
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
