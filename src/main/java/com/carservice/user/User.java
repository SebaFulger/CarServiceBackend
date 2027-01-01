package com.carservice.user;

import com.carservice.tenancy.BusinessEntity;
import com.carservice.tenancy.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "users")
public class User extends BusinessEntity {

    private String email;
    private String fullName;
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    private Role role;

    private boolean active;

    /**
     * Not Hibernate's @SoftDelete, which would also hide the row in joins: past work orders still show the name of a
     * colleague who has left. Queries for people who still work here have to check it.
     */
    private Instant deletedAt;

    /**
     * The last day on which they got the notification of the morning. Only one statement sets it: somebody who saves this
     * colleague at the same moment would put back the day of before.
     */
    @Column(insertable = false, updatable = false)
    private LocalDate morningNoticeOn;

    protected User() {}

    public User(String email, String fullName, String passwordHash, Role role) {
        this.email = email;
        this.fullName = fullName;
        this.passwordHash = passwordHash;
        this.role = role;
        this.active = true;
    }

    public void update(String fullName, Role role, boolean active) {
        this.fullName = fullName;
        this.role = role;
        this.active = active;
    }

    void rename(String fullName) {
        this.fullName = fullName;
    }

    public void changeEmail(String newEmail) {
        this.email = newEmail;
    }

    public void changePassword(String newHash) {
        this.passwordHash = newHash;
    }

    public void remove(Instant now) {
        this.deletedAt = now;
    }

    public UserProfile profile() {
        return new UserProfile(fullName, email, role, active);
    }

    public String getEmail() {
        return email;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Role getRole() {
        return role;
    }

    public boolean isActive() {
        return active;
    }

    /** By the address that erase_user() leaves. */
    public boolean isErased() {
        return email.endsWith("@deleted.invalid");
    }

    /** Whether appointments can be made with them. The database says the same in {@link UserRepository#findMechanics}. */
    public boolean canBeBooked() {
        return active && role != Role.READ_ONLY;
    }

    boolean isActiveOwner() {
        return active && role == Role.OWNER;
    }
}
