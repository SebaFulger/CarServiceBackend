package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.Language;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.erasure.ShopClosed;
import com.carservice.mail.EmailQueue;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.shop.ShopStatus;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.user.Credentials;
import com.carservice.user.User;
import com.carservice.user.UserLostAccess;
import com.carservice.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

/** The table of refresh results in ADR 0002, row by row, and the checks at sign-in. */
@ExtendWith(OutputCaptureExtension.class)
class SessionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    private static final Instant EARLIER = NOW.minus(Duration.ofHours(1));
    private static final Instant LATER = NOW.plus(Duration.ofDays(1));
    private static final String PRESENTED = "hash-of-the-presented-token";
    private static final String HASH = "hash-of-the-password";

    private final UserSessionRepository sessions = mock();
    private final RefreshTokenRepository tokens = mock();
    private final AccountLinkRepository links = mock();
    private final UserRepository users = mock();
    private final ShopRepository shops = mock();
    private final EmailQueue emails = mock();
    private final List<RefreshToken> issued = new ArrayList<>();

    private final SessionService service = new SessionService(
            sessions,
            tokens,
            links,
            users,
            shops,
            mock(),
            accessTokens(),
            emails,
            mock(),
            new SessionProperties(Duration.ofDays(14), Duration.ofDays(90), Duration.ofSeconds(30), true),
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final Shop shop = new Shop(UUID.randomUUID(), "Atelier Nord", Language.RO);
    private final User user = withId(new User("ana@nord.test", "Ana Pop", HASH, Role.MECHANIC), UUID.randomUUID());
    private UserSession session = withId(
            new UserSession(user.getId(), SessionClient.WEB, EARLIER, NOW.plus(Duration.ofDays(89))),
            UUID.randomUUID());

    @BeforeEach
    void storeEverything() {
        ReflectionTestUtils.setField(user, "shopId", shop.getId());
        ReflectionTestUtils.setField(user, "version", 4);
        ReflectionTestUtils.setField(session, "shopId", shop.getId());
        when(shops.findById(shop.getId())).thenReturn(Optional.of(shop));
        when(shops.findAndLockShared(shop.getId())).thenReturn(Optional.of(shop));
        when(users.find(user.getId())).thenReturn(Optional.of(user));
        when(users.findAndLock(user.getId())).thenReturn(Optional.of(user));
        when(users.findAndLockShared(user.getId())).thenReturn(Optional.of(user));
        when(sessions.save(any())).thenAnswer(call -> session = withId(call.getArgument(0), UUID.randomUUID()));
        when(tokens.save(any())).thenAnswer(call -> {
            RefreshToken token = withId(call.getArgument(0), UUID.randomUUID());
            issued.add(token);
            return token;
        });
    }

    @Test
    void startsASessionForAProvenPassword() {
        IssuedSession started = service.start(proven(HASH), SessionClient.MOBILE);

        assertThat(started.sessionId()).isEqualTo(session.getId());
        assertThat(started.user().email()).isEqualTo("ana@nord.test");
        assertThat(started.accessTokenLifetime()).isEqualTo(Duration.ofMinutes(15));
        assertThat(started.refreshTokenLifetime()).isEqualTo(Duration.ofDays(14));
        assertThat(session.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(90)));
        assertThat(session.belongsTo(SessionClient.MOBILE)).isTrue();
    }

    @Test
    void refusesToStartIfThePasswordChangedAfterItWasChecked() {
        assertRefused(ErrorCode.INVALID_CREDENTIALS, () -> service.start(proven("older"), SessionClient.WEB));
    }

    @Test
    void refusesToStartForADisabledAccountOrASuspendedShop() {
        user.update("Ana Pop", Role.MECHANIC, false);
        assertRefused(ErrorCode.ACCOUNT_DISABLED, () -> service.start(proven(HASH), SessionClient.WEB));

        user.update("Ana Pop", Role.MECHANIC, true);
        suspendShop();
        assertRefused(ErrorCode.SHOP_SUSPENDED, () -> service.start(proven(HASH), SessionClient.WEB));

        shop.close(EARLIER);
        assertRefused(ErrorCode.SHOP_CLOSED, () -> service.start(proven(HASH), SessionClient.WEB));
    }

    /** The shop before the person, as whoever closes it does. */
    @Test
    void letsNobodyCloseTheShopUntilTheSessionExists() {
        service.start(proven(HASH), SessionClient.WEB);

        var order = inOrder(shops, users, sessions);
        order.verify(shops).findAndLockShared(shop.getId());
        order.verify(users).findAndLockShared(user.getId());
        order.verify(sessions).save(any());
    }

    @Test
    void endsTheSessionsAndTheOpenLinksOfSomeoneWhoLosesAccess() {
        service.endAll(new UserLostAccess(user.getId()));

        verify(sessions).revokeAll(user.getId(), NOW);
        verify(links).deleteAll(user.getId());
    }

    @Test
    void endsAllSessionsOfAShopThatIsClosed() {
        service.endAll(new ShopClosed());

        verify(sessions).revokeAll(NOW);
    }

    @Test
    void exchangesTheCurrentTokenForItsChild() {
        RefreshToken current = store(PRESENTED, null, LATER);

        IssuedSession renewed = service.exchange(PRESENTED, SessionClient.WEB);

        assertThat(current.isCurrent()).isFalse();
        assertThat(issued).singleElement().satisfies(child -> {
            assertThat(child.isCurrent()).isTrue();
            assertThat(parentOf(child)).isEqualTo(current.getId());
        });
        assertThat(renewed.refreshToken()).isNotBlank();
        assertThat(session.isOpen(NOW)).isTrue();
    }

    @Test
    void endsATokenNoLaterThanItsSession() {
        ReflectionTestUtils.setField(session, "expiresAt", NOW.plus(Duration.ofDays(3)));
        store(PRESENTED, null, LATER);

        IssuedSession renewed = service.exchange(PRESENTED, SessionClient.WEB);

        assertThat(renewed.refreshTokenLifetime()).isEqualTo(Duration.ofDays(3));
    }

    @Test
    void replacesTheChildWhenItsParentComesBackWithinTheWindow() {
        RefreshToken parent = store(PRESENTED, null, LATER);
        parent.use(NOW.minusSeconds(30));
        RefreshToken lost = store("lost", parent, LATER);

        service.exchange(PRESENTED, SessionClient.WEB);

        assertThat(lost.isCurrent()).isFalse();
        assertThat(issued)
                .singleElement()
                .satisfies(child -> assertThat(parentOf(child)).isEqualTo(parent.getId()));
        assertThat(session.isOpen(NOW)).isTrue();
    }

    @Test
    void endsTheSessionWhenAUsedTokenComesBackAfterTheWindow() {
        RefreshToken parent = store(PRESENTED, null, LATER);
        parent.use(NOW.minusSeconds(31));
        store("child", parent, LATER);

        assertReuseEndsTheSession();
    }

    /** Ten minutes in a cellar, or ten days in a drawer: as long as nobody has used the child, it may never have arrived. */
    @Test
    void replacesTheChildOnAPhoneHoweverLateItsParentComesBack() {
        signInOnAPhone();
        RefreshToken parent = store(PRESENTED, null, EARLIER);
        parent.use(NOW.minus(Duration.ofDays(10)));
        RefreshToken lost = store("lost", parent, LATER);

        service.exchange(PRESENTED, SessionClient.MOBILE);

        assertThat(lost.isCurrent()).isFalse();
        assertThat(issued)
                .singleElement()
                .satisfies(child -> assertThat(parentOf(child)).isEqualTo(parent.getId()));
        assertThat(session.isOpen(NOW)).isTrue();
    }

    /** Whoever has copied a token gets nothing with it once the phone has gone on. */
    @Test
    void endsTheSessionOfAPhoneWhenTheChildOfAUsedTokenHasBeenUsed() {
        signInOnAPhone();
        RefreshToken grandparent = store(PRESENTED, null, LATER);
        grandparent.use(NOW.minusSeconds(5));
        RefreshToken parent = store("parent", grandparent, LATER);
        parent.use(NOW.minusSeconds(2));
        store("current", parent, LATER);

        assertReuseEndsTheSession();
    }

    /** The phone comes back with its own token after a thief has used the one before. */
    @Test
    void endsTheSessionOfAPhoneWhoseChildWasReplaced() {
        signInOnAPhone();
        RefreshToken parent = store("parent", null, LATER);
        parent.use(NOW.minus(Duration.ofDays(1)));
        store(PRESENTED, parent, LATER).retire(NOW.minus(Duration.ofHours(1)));
        store("current", parent, LATER);

        assertReuseEndsTheSession();
    }

    /** Otherwise a copied token would outlive the two weeks after which an unused session is over. */
    @Test
    void refusesTheParentOfAChildThatHasExpiredWithoutChangingAnything() {
        signInOnAPhone();
        RefreshToken parent = store(PRESENTED, null, EARLIER);
        parent.use(NOW.minus(Duration.ofDays(14)));
        RefreshToken expired = store("expired", parent, NOW);

        assertRefused(ErrorCode.SESSION_ENDED, () -> service.exchange(PRESENTED, SessionClient.MOBILE));

        assertThat(expired.isCurrent()).isTrue();
        assertThat(session.isOpen(NOW)).isTrue();
        assertThat(issued).isEmpty();
    }

    @Test
    void endsTheSessionWhenTheChildOfAUsedTokenIsNoLongerCurrent() {
        RefreshToken grandparent = store(PRESENTED, null, LATER);
        grandparent.use(NOW.minusSeconds(5));
        RefreshToken parent = store("parent", grandparent, LATER);
        parent.use(NOW.minusSeconds(2));
        store("current", parent, LATER);

        assertReuseEndsTheSession();
    }

    @Test
    void endsTheSessionWhenARetiredTokenIsUsed() {
        RefreshToken parent = store("parent", null, LATER);
        parent.use(NOW.minusSeconds(5));
        store(PRESENTED, parent, LATER).retire(NOW.minusSeconds(2));
        store("current", parent, LATER);

        assertReuseEndsTheSession();
    }

    @Test
    void warnsAboutAReusedTokenWithTheIdsToLookFor(CapturedOutput log) {
        store(PRESENTED, null, LATER).retire(EARLIER);
        store("current", null, LATER);

        assertReuseEndsTheSession();

        assertThat(log.getOut())
                .containsOnlyOnce("WARN")
                .contains(session.getId().toString(), user.getId().toString())
                .doesNotContain(PRESENTED);
    }

    @Test
    void refusesAnExpiredTokenWithoutChangingAnything() {
        assertRefusedWithoutChange(store(PRESENTED, null, NOW), SessionClient.WEB);
    }

    @Test
    void refusesATokenOfTheOtherClientWithoutChangingAnything() {
        assertRefusedWithoutChange(store(PRESENTED, null, LATER), SessionClient.MOBILE);
    }

    @Test
    void refusesATokenOfADisabledAccountWithoutChangingAnything() {
        user.update("Ana Pop", Role.MECHANIC, false);

        assertRefusedWithoutChange(store(PRESENTED, null, LATER), SessionClient.WEB);
    }

    @Test
    void refusesATokenOfASuspendedShopWithoutChangingAnything() {
        suspendShop();

        assertRefusedWithoutChange(store(PRESENTED, null, LATER), SessionClient.WEB);
    }

    @Test
    void refusesTokensOfAnEndedSessionAndUnknownOnes() {
        store(PRESENTED, null, LATER);
        session.revoke(EARLIER);

        assertRefused(ErrorCode.SESSION_ENDED, () -> service.exchange(PRESENTED, SessionClient.WEB));
        assertRefused(ErrorCode.SESSION_ENDED, () -> service.exchange("unknown", SessionClient.WEB));
    }

    @Test
    void signsOutOnlyTheClientTheTokenWasIssuedFor() {
        store(PRESENTED, null, LATER);

        service.end(PRESENTED, SessionClient.MOBILE, null);
        assertThat(session.isOpen(NOW)).isTrue();

        service.end(PRESENTED, SessionClient.WEB, null);
        assertThat(session.isOpen(NOW)).isFalse();
    }

    @Test
    void endsNoOtherSessionThanTheOneThatWasMeant() {
        store(PRESENTED, null, LATER);

        assertThat(service.end(PRESENTED, SessionClient.WEB, UUID.randomUUID())).isFalse();
        assertThat(session.isOpen(NOW)).isTrue();

        assertThat(service.end("unknown", SessionClient.WEB, UUID.randomUUID())).isTrue();
        assertThat(service.end(PRESENTED, SessionClient.WEB, session.getId())).isTrue();
        assertThat(session.isOpen(NOW)).isFalse();
    }

    @Test
    void replacesOnlyThePasswordThatWasChecked() {
        var me = new SignedInUser(user.getId(), shop.getId(), session.getId(), Role.MECHANIC);

        assertThat(service.replacePassword(me, "older", "new")).isFalse();
        assertThat(user.getPasswordHash()).isEqualTo(HASH);

        assertThat(service.replacePassword(me, HASH, "new")).isTrue();
        assertThat(user.getPasswordHash()).isEqualTo("new");
        verify(links).deleteAll(user.getId());
        verify(emails).forgetSentTo("ana@nord.test");
    }

    private void assertReuseEndsTheSession() {
        SessionClient client = session.belongsTo(SessionClient.WEB) ? SessionClient.WEB : SessionClient.MOBILE;

        assertRefused(ErrorCode.SESSION_ENDED, () -> service.exchange(PRESENTED, client));

        assertThat(session.isOpen(NOW)).isFalse();
        assertThat(issued).isEmpty();
    }

    private void signInOnAPhone() {
        ReflectionTestUtils.setField(session, "client", SessionClient.MOBILE);
    }

    private void assertRefusedWithoutChange(RefreshToken token, SessionClient client) {
        assertRefused(ErrorCode.SESSION_ENDED, () -> service.exchange(PRESENTED, client));

        assertThat(token.isCurrent()).isTrue();
        assertThat(session.isOpen(NOW)).isTrue();
        assertThat(issued).isEmpty();
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }

    private Credentials proven(String hash) {
        return new Credentials(user.getId(), shop.getId(), hash);
    }

    /** The last token stored as current is the one the session finds. */
    private RefreshToken store(String hash, RefreshToken parent, Instant expiresAt) {
        UUID parentId = parent == null ? null : parent.getId();
        RefreshToken token =
                withId(new RefreshToken(session.getId(), parentId, hash, EARLIER, expiresAt), UUID.randomUUID());
        when(tokens.findSessionId(anyString()))
                .thenAnswer(call -> "unknown".equals(call.getArgument(0)) ? Optional.empty() : sessionId());
        when(sessions.findAndLock(session.getId())).thenReturn(Optional.of(session));
        when(tokens.findByTokenHash(hash)).thenReturn(Optional.of(token));
        when(tokens.findCurrent(session.getId())).thenReturn(Optional.of(token));
        return token;
    }

    private Optional<UUID> sessionId() {
        return Optional.of(session.getId());
    }

    private void suspendShop() {
        ReflectionTestUtils.setField(shop, "status", ShopStatus.SUSPENDED);
    }

    private static Object parentOf(RefreshToken token) {
        return ReflectionTestUtils.getField(token, "parentId");
    }

    private static <T> T withId(T entity, UUID id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private static AccessTokens accessTokens() {
        var key = new JwtProperties.Key("k1", Base64.getEncoder().encodeToString(new byte[32]));
        return new AccessTokens(
                new JwtProperties("carservice", Duration.ofMinutes(15), List.of(key)), Clock.systemUTC());
    }
}
