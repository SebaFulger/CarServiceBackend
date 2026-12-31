package com.carservice.user;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Finds only people who still work in the shop, unless it says otherwise. */
public interface UserRepository extends Repository<User, UUID> {

    User save(User user);

    User saveAndFlush(User user);

    @Query("select u from User u where u.deletedAt is null")
    Page<User> findAll(Pageable page);

    @Query("select u from User u where u.id = :id and u.deletedAt is null")
    Optional<User> find(UUID id);

    /** Everyone who can be booked, by name. */
    @Query("""
            select u from User u
            where u.role <> com.carservice.tenancy.Role.READ_ONLY and u.active and u.deletedAt is null
            order by u.fullName, u.id""")
    List<User> findMechanics(Limit limit);

    /** Also someone who has left. */
    @Query("select u from User u where u.id = :id")
    Optional<User> findIncludingFormer(UUID id);

    /** Holds off anything that would end the user's sessions until this transaction is over. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select u from User u where u.id = :id and u.deletedAt is null")
    Optional<User> findAndLockShared(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id and u.deletedAt is null")
    Optional<User> findAndLock(UUID id);

    /**
     * Of the deactivated owners too, but not of those who have deleted their account: they have no address any more.
     *
     * @param others whatever their role is by now, and even if they have left
     */
    @Query("""
            select distinct u.email from User u
            where (u.role = com.carservice.tenancy.Role.OWNER and u.deletedAt is null or u.id in :others)
              and u.email not like '%@deleted.invalid'
            order by u.email""")
    List<String> findEmailsOfOwnersAnd(Collection<UUID> others);

    @Query("""
            select u.email from User u
            where u.role = com.carservice.tenancy.Role.OWNER and u.active and u.deletedAt is null order by u.email""")
    List<String> findEmailsOfActiveOwners();

    @Query("select count(u) > 0 from User u where u.email = :email and u.deletedAt is null")
    boolean existsByEmail(String email);

    @Query("""
            select count(u) from User u
            where u.role = com.carservice.tenancy.Role.OWNER and u.active and u.deletedAt is null""")
    long countActiveOwners();

    @Query("""
            select new com.carservice.user.Credentials(u.id, u.shopId, u.passwordHash)
            from User u
            where u.email = :email and u.deletedAt is null""")
    Optional<Credentials> findCredentials(String email);
}
