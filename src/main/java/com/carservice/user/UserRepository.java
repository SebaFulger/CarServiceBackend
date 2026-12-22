package com.carservice.user;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Finds only people who still work in the shop. */
public interface UserRepository extends Repository<User, UUID> {

    User save(User user);

    @Query("select u from User u where u.id = :id and u.deletedAt is null")
    Optional<User> find(UUID id);

    /** Holds off anything that would end the user's sessions until this transaction is over. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select u from User u where u.id = :id and u.deletedAt is null")
    Optional<User> findAndLockShared(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id and u.deletedAt is null")
    Optional<User> findAndLock(UUID id);

    @Query("""
            select new com.carservice.user.Credentials(u.id, u.shopId, u.passwordHash)
            from User u
            where u.email = :email and u.deletedAt is null""")
    Optional<Credentials> findCredentials(String email);
}
