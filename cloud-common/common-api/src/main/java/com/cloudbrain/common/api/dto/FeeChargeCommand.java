package com.cloudbrain.common.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FeeChargeCommand {
    private Long feeOrderId;
    private String paymentMethod;
    private String payerName;
    private String remark;
}
