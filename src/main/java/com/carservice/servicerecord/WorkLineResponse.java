package com.carservice.servicerecord;

import com.carservice.jobtemplate.WorkLineKind;
import java.math.BigDecimal;

public record WorkLineResponse(
        WorkLineKind kind, String description, BigDecimal quantity, BigDecimal unitPrice, BigDecimal lineTotal) {}
