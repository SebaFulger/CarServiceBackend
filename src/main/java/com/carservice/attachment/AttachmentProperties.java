package com.carservice.attachment;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/** @param perShop how much all files of a shop may take together, without those that are deleted */
@Validated
@ConfigurationProperties("app.attachments")
record AttachmentProperties(@NotNull DataSize perShop) {}
