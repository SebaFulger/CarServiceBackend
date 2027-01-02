package com.carservice.message;

import java.util.UUID;

/** A message whose time has come. Whether it still holds is looked at in the scope of its shop. */
record DueMessage(UUID shopId, UUID id) {}
