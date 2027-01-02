package com.carservice.legal;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface TermsAcceptanceRepository extends Repository<TermsAcceptance, UUID> {

    boolean existsByVersion(LocalDate version);

    TermsAcceptance saveAndFlush(TermsAcceptance acceptance);
}
