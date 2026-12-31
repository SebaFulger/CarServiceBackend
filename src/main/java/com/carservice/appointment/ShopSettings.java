package com.carservice.appointment;

import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * The settings of a shop that only an owner changes. Not on the shop itself, whose row nearly every request reads or locks.
 * The opening hours are rows of their own, and this one has the version for all.
 */
@Entity
@Table(name = "shop_settings")
class ShopSettings extends BusinessEntity {

    /** Of a shop that has none yet. */
    static final int NEVER_SAVED = -1;

    void changed(Instant now) {
        touch(now);
    }
}
