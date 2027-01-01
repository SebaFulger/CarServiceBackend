package com.carservice.legal;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** @param heading null for what stands before the first one */
record LegalSection(@Nullable String heading, List<LegalBlock> blocks) {}
