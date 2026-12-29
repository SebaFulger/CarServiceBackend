package com.carservice.auth;

import com.carservice.common.Language;
import java.util.UUID;

/** Someone who asked for a shop and has not confirmed the address yet. The id becomes the id of the shop. */
record Registration(UUID id, String email, String shopName, String fullName, String passwordHash, Language language) {}
