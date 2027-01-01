package com.carservice.customer;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface CustomerRepository extends Repository<Customer, UUID> {

    Customer saveAndFlush(Customer customer);

    Optional<Customer> findById(UUID id);

    List<Customer> findByIdIn(Collection<UUID> ids);

    Page<Customer> findAll(Specification<Customer> filter, Pageable page);

    /** Keeps the customer as they are until this transaction is over. Lock the customer first, then the vehicle. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from Customer c where c.id = :id")
    Optional<Customer> findAndLockShared(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Customer c where c.id = :id")
    Optional<Customer> findAndLock(UUID id);

    /**
     * Whoever can still get something at one of these addresses, and the customer who has the message, if they have not said no
     * yet. Locked in one order, because two people can press the links of two duplicates at the same moment.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from Customer c
            where c.id = :id and c.messagesStoppedAt is null
               or (c.id = :id or function('mailbox_key', c.email) in :emails or function('phone_key', c.phone) in :phones
                   or function('regexp_substr', function('phone_key', c.phone), :numbers) is not null)
                  and (c.smsConsentAt is not null or c.emailConsentAt is not null or c.marketingConsentAt is not null)
            order by c.id""")
    List<Customer> findAndLockToStop(
            UUID id, Collection<String> emails, Collection<String> phones, String numbers, Limit limit);

    @Query("""
            select count(c) > 0 from Customer c
            where (c.id = :id or function('mailbox_key', c.email) in :emails or function('phone_key', c.phone) in :phones
                   or function('regexp_substr', function('phone_key', c.phone), :numbers) is not null)
              and (c.smsConsentAt is not null or c.emailConsentAt is not null or c.marketingConsentAt is not null)""")
    boolean isAnybodyReachedAt(UUID id, Collection<String> emails, Collection<String> phones, String numbers);

    /** When somebody else at one of these addresses said no last, and has not agreed again. */
    @Query("""
            select max(c.messagesStoppedAt) from Customer c
            where c.id <> :id and (function('mailbox_key', c.email) in :emails or function('phone_key', c.phone) in :phones
                   or function('regexp_substr', function('phone_key', c.phone), :numbers) is not null)""")
    Optional<Instant> findLastStopOfOthers(
            UUID id, Collection<String> emails, Collection<String> phones, String numbers);

    /**
     * Leaves out customers without a vehicle. This package lies below the one that owns vehicles, so the query names
     * the entity and the code does not use it.
     */
    @Query("""
            select new com.carservice.customer.OwnedVehicles(v.customerId, count(v))
            from Vehicle v
            where v.customerId in :customerIds
            group by v.customerId""")
    List<OwnedVehicles> countVehicles(Collection<UUID> customerIds);
}
