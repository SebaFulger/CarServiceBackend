package com.carservice.appointment;

import com.carservice.user.User;
import org.jspecify.annotations.Nullable;

record TimeOffRow(TimeOff timeOff, @Nullable User mechanic) {}
