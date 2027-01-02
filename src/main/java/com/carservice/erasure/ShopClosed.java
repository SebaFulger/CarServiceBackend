package com.carservice.erasure;

/** Published when a shop is closed, while its row is locked. All its sessions have to end too. */
public record ShopClosed() {}
