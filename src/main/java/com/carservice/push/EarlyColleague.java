package com.carservice.push;

import com.carservice.tenancy.Role;
import java.util.UUID;

/** Somebody who has not had the notification of this morning yet. */
record EarlyColleague(UUID id, Role role) {}
