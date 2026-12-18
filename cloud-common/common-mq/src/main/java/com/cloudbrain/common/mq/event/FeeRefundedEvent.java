package com.cloudbrain.common.mq.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record FeeRefundedEvent(
        Long feeOrderId,
        String orderNo,
        Long patientId,
        Long registrationId,
        Long visitId,
        String businessType,
        Long businessId,
        BigDecimal refundAmount,
        String reason,
        Long operatorUserId,
        LocalDateTime refundedAt
) {
}
