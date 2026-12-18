package com.doctor.platform.modules.outpatient.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("encounter_context")
public class EncounterContext {

    @TableId(type = IdType.AUTO)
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
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
