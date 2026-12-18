package com.cloudbrain.common.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FeeOrderSummaryDto {
    private Long feeOrderId;
    private String orderNo;
    private Long patientId;
    private Long registrationId;
    private Long visitId;
    private String businessType;
    private Long businessId;
    private BigDecimal totalAmount;
    private BigDecimal paidAmount;
    private BigDecimal refundAmount;
    private String status;
}
