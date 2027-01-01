package com.carservice.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface RefreshTokenRepository extends Repository<RefreshToken, UUID> {

    RefreshToken save(RefreshToken token);

    void flush();

    /** Only the id, because the token itself must not be read before its session is locked. */
    @Query("select t.sessionId from RefreshToken t where t.tokenHash = :hash")
    Optional<UUID> findSessionId(String hash);

    Optional<RefreshToken> findByTokenHash(String hash);

    @Query("select t from RefreshToken t where t.sessionId = :sessionId and t.usedAt is null and t.retiredAt is null")
    Optional<RefreshToken> findCurrent(UUID sessionId);
}
