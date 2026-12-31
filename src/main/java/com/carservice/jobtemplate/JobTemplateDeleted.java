package com.carservice.jobtemplate;

import java.util.UUID;

/** Published while the template is locked. Nobody can be reminded of its work any more. */
public record JobTemplateDeleted(UUID jobTemplateId) {}
