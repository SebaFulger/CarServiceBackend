package com.carservice.requestkey;

import com.carservice.common.Ids;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.common.security.RateCounters;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Does a request once, however often a client sends it, because on a phone answers get lost (ADR 0017). Only inside the
 * transaction of the work: if that fails, the key is free again.
 *
 * <p>The key comes before every lock, so whoever waits for it holds nothing that the other one needs.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class RequestKeys {

    public static final String HEADER = "Idempotency-Key";

    /** A phone may keep what it could not send for as long. */
    private static final Duration KEPT_FOR = Duration.ofDays(30);

    private static final Duration DAY = Duration.ofDays(1);

    private final RequestKeyRepository keys;
    private final RequestKeyProperties limits;
    private final RateCounters newKeys;
    private final Clock clock;

    RequestKeys(RequestKeyRepository keys, RequestKeyProperties limits, Clock clock) {
        this.keys = keys;
        this.limits = limits;
        this.newKeys = new RateCounters(DAY, clock);
        this.clock = clock;
    }

    /**
     * @param key null if the client sent none, and then the work is always done
     * @param work returns the id of what it has made
     * @return the id of what was made, now or the first time. By now someone may have changed or deleted it.
     * @throws ApiException with RATE_LIMITED if the shop has used too many new keys, and then the work is not done
     */
    public UUID once(SignedInUser me, @Nullable UUID key, KeyedOperation operation, Supplier<UUID> work) {
        if (key == null) {
            return work.get();
        }
        if (keys.insertIfNew(Ids.next(), me.shopId(), key, operation, clock.instant()) == 0) {
            return find(key, operation).orElseThrow();
        }
        requireRoomForAnother(me.shopId());
        UUID result = work.get();
        keys.setResult(key, result);
        return result;
    }

    /**
     * For a change of something that is there already. A key that has changed something else is refused, or the answer
     * would show another thing than the one in the address.
     */
    public void once(SignedInUser me, @Nullable UUID key, KeyedOperation operation, UUID changed, Runnable work) {
        UUID result = once(me, key, operation, () -> {
            work.run();
            return changed;
        });
        if (!result.equals(changed)) {
            throw usedForSomethingElse();
        }
    }

    /** What a finished request with this key has made. For work that is too slow to be done in vain. */
    public Optional<UUID> find(UUID key, KeyedOperation operation) {
        return keys.findByKey(key).map(used -> {
            if (used.getOperation() != operation) {
                throw usedForSomethingElse();
            }
            return used.getResult();
        });
    }

    @Transactional
    public int deleteOld() {
        return keys.deleteOlderThan(clock.instant().minus(KEPT_FOR));
    }

    /**
     * Each new key stays for 30 days on the disk that all shops share, also if the request has changed nothing and the
     * audit log has no trace of it. A repeat is never refused, and a phone keeps what is refused and sends it again later.
     */
    private void requireRoomForAnother(UUID shopId) {
        newKeys.count(shopId, limits.perDay(), DAY).ifPresent(wait -> {
            throw ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, wait);
        });
    }

    private static ApiException usedForSomethingElse() {
        return ApiException.invalidField(HEADER, FieldErrorCode.INVALID_VALUE);
    }
}
