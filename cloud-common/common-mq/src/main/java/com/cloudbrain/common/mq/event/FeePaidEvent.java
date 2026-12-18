package com.cloudbrain.common.mq.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record FeePaidEvent(
        Long feeOrderId,
        String orderNo,
        Long patientId,
        Long registrationId,
        Long visitId,
        String businessType,
        Long businessId,
        BigDecimal paidAmount,
        Long operatorUserId,
        LocalDateTime paidAt
) {
}
