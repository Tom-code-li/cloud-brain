package com.doctor.platform.prescription.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

@Data
@Builder
public class PrescriptionItemResponse {

    private Long prescriptionItemId;
    private Long drugId;
    private String drugName;
    private String specification;
    private BigDecimal unitPrice;
    private BigDecimal quantity;
    private BigDecimal amount;
    private String dosage;
    private String frequency;
    private String usageMethod;
    private Integer days;
    private String status;
}
