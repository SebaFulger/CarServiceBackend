package com.carservice.auth;

import com.carservice.common.Language;
import java.util.UUID;

/** An address that somebody wants a shop for. The id becomes the id of the shop. */
record Registration(UUID id, String email, Language language) {}
