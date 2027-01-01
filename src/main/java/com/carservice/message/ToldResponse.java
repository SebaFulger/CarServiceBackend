package com.carservice.message;

import com.carservice.customer.ContactChannel;
import java.time.Instant;

/** @param at when it left, or while it waits, when it will */
record ToldResponse(ContactChannel channel, MessageStatus status, Instant at) {}
