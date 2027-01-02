package com.carservice.user;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param perDay how many a shop may send */
@Validated
@ConfigurationProperties("app.invitations")
record InvitationProperties(@Positive int perDay) {}
