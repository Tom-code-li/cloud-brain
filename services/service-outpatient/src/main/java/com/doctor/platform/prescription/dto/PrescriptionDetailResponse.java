package com.doctor.platform.prescription.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class PrescriptionDetailResponse {

    private Long prescriptionId;
    private String prescriptionNo;
    private Long visitId;
    private Long recordId;
    private Long patientId;
    private Long doctorId;
    private BigDecimal totalAmount;
    private String feeStatus;
    private String auditStatus;
    private String auditNote;
    private String status;
    private String diagnosis;
    private String usageNote;
    private LocalDateTime auditedAt;
    private LocalDateTime createdAt;
    private List<PrescriptionItemResponse> items;
}
