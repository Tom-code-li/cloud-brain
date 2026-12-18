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
public class PrescriptionAuditResultDto {
    /** PASS, WARN, BLOCK */
    private String riskLevel;
    private boolean blocked;
    private boolean degraded;
    private List<AuditIssue> issues;
    private List<RagCitation> citations;
    private String summary;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AuditIssue {
        /** ALLERGY, DDI, DUPLICATE, DOSAGE, STOCK */
        private String dimension;
        /** BLOCK, WARN, INFO */
        private String severity;
        private String drugName;
        private String detail;
        private String suggestion;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RagCitation {
        private String docName;
        private String section;
        private String snippet;
    }
}
