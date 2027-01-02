package com.carservice.feature;

import java.util.List;

/** @param changes the last ten, newest first */
public record FeatureStateResponse(Feature feature, boolean enabled, List<FeatureChangeResponse> changes) {}
