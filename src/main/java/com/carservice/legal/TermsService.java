package com.carservice.legal;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.UniqueRule;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Who has accepted the terms and the processing agreement. Once for a shop and a version, whichever owner it was (ADR 0031). */
@Service
public class TermsService {

    private final LegalTexts texts;
    private final TermsAcceptanceRepository acceptances;
    private final Clock clock;

    TermsService(LegalTexts texts, TermsAcceptanceRepository acceptances, Clock clock) {
        this.texts = texts;
        this.acceptances = acceptances;
        this.clock = clock;
    }

    /** @return the version that counts, or null as long as the texts are a draft */
    public @Nullable LocalDate currentVersion() {
        return texts.versionToAccept().orElse(null);
    }

    /** @return the version to ask this person for, or null if there is nothing to ask. Only an owner can accept */
    @Transactional(readOnly = true)
    public @Nullable LocalDate versionToAskFor(Role role) {
        return texts.versionToAccept()
                .filter(version -> role == Role.OWNER && !acceptances.existsByVersion(version))
                .orElse(null);
    }

    /**
     * Part of the transaction that makes the shop. Nothing is noted for another version than the one that counts: the owner is
     * asked after signing in.
     *
     * @param ticked what the owner has seen, or null without a tick
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void noteForNewShop(UUID owner, @Nullable LocalDate ticked) {
        texts.versionToAccept().filter(version -> version.equals(ticked)).ifPresent(version -> note(owner, version));
    }

    /**
     * Without a transaction around it, because the database decides which of two owners was first, and the other one is answered
     * the same.
     *
     * @throws ApiException with STALE_VERSION if another version counts by now, or none
     */
    void accept(SignedInUser me, LocalDate version) {
        if (!version.equals(currentVersion())) {
            throw new ApiException(ErrorCode.STALE_VERSION);
        }
        if (acceptances.existsByVersion(version)) {
            return;
        }
        try {
            note(me.userId(), version);
        } catch (DataIntegrityViolationException e) {
            if (!UniqueRule.TERMS.isBrokenBy(e)) {
                throw e;
            }
        }
    }

    private void note(UUID owner, LocalDate version) {
        acceptances.saveAndFlush(new TermsAcceptance(owner, version, clock.instant()));
    }
}
