package com.cloudbrain.common.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrescriptionAuditRequestDto {
    private Long patientId;
    private Long visitId;
    private String diagnosis;
    private String allergyHistory;
    private String pastHistory;
    private List<PrescriptionDrugItemDto> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PrescriptionDrugItemDto {
        private Long drugId;
        private String drugCode;
        private String drugName;
        private String dosage;
        private String frequency;
        private Integer days;
        private Integer quantity;
    }
}
