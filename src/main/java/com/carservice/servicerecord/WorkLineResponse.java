package com.carservice.servicerecord;

import com.carservice.jobtemplate.WorkLineKind;
import java.math.BigDecimal;

record WorkLineResponse(
        WorkLineKind kind, String description, BigDecimal quantity, BigDecimal unitPrice, BigDecimal lineTotal) {}
