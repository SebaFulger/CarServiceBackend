package com.carservice.jobtemplate;

import java.util.UUID;

/** A type of work, as a job and the maintenance of a vehicle name it. */
public record JobTemplateSummary(UUID id, String name) {}
