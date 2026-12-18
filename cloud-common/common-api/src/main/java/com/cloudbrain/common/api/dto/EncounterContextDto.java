package com.cloudbrain.common.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Unified clinical encounter context passed seamlessly across:
 * Pre-visit (AI Triage) -> In-visit (AI EMR) -> Prescription (Smart Rx) -> Post-visit (MCP).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EncounterContextDto {
    private Long contextId;
    private Long registrationId;
    private Long visitId;
    private Long patientId;
    private String preTriageSummary;
    private String uploadedMediaAnalysis;
    private String riskFlags;
    private String voiceTranscriptUrl;
    private String emrAiDraft;
    private String reportAiSummary;
    private String prescriptionAuditSnapshot;
    private String postVisitPlan;
    private LocalDateTime updatedAt;
}
