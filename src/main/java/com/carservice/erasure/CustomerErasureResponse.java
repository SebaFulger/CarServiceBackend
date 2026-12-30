package com.carservice.erasure;

/** What the shop can still see of a customer and would lose with them. */
public record CustomerErasureResponse(int vehicles, int serviceRecords, int attachments) {}
