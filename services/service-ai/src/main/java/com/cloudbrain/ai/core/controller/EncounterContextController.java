package com.cloudbrain.ai.core.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudbrain.ai.core.entity.EncounterContextEntity;
import com.cloudbrain.ai.core.mapper.EncounterContextMapper;
import com.cloudbrain.common.api.dto.EncounterContextDto;
import com.cloudbrain.common.core.api.R;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

/**
 * Unified EncounterContext relay API bridging Pre-visit (Track A) -> In-visit (Track B) -> Post-visit (Track C).
 */
@RestController
@RequestMapping("/api/ai/context")
public class EncounterContextController {

    private final EncounterContextMapper contextMapper;

    public EncounterContextController(EncounterContextMapper contextMapper) {
        this.contextMapper = contextMapper;
    }

    @GetMapping
    public R<EncounterContextDto> getContext(@RequestParam(required = false) Long registrationId,
                                             @RequestParam(required = false) Long visitId) {
        LambdaQueryWrapper<EncounterContextEntity> wrapper = new LambdaQueryWrapper<>();
        if (visitId != null) {
            wrapper.eq(EncounterContextEntity::getVisitId, visitId);
        } else if (registrationId != null) {
            wrapper.eq(EncounterContextEntity::getRegistrationId, registrationId);
        } else {
            return R.ok(null);
        }
        wrapper.orderByDesc(EncounterContextEntity::getUpdatedAt).last("LIMIT 1");
        EncounterContextEntity entity = contextMapper.selectOne(wrapper);
        return R.ok(entity == null ? null : toDto(entity));
    }

    @PostMapping
    public R<EncounterContextDto> upsertContext(@RequestBody EncounterContextDto request) {
        EncounterContextEntity entity = null;
        if (request.getVisitId() != null) {
            entity = contextMapper.selectOne(new LambdaQueryWrapper<EncounterContextEntity>()
                    .eq(EncounterContextEntity::getVisitId, request.getVisitId()).last("LIMIT 1"));
        }
        if (entity == null && request.getRegistrationId() != null) {
            entity = contextMapper.selectOne(new LambdaQueryWrapper<EncounterContextEntity>()
                    .eq(EncounterContextEntity::getRegistrationId, request.getRegistrationId()).last("LIMIT 1"));
        }
        if (entity == null) {
            entity = new EncounterContextEntity();
            entity.setPatientId(request.getPatientId());
            entity.setRegistrationId(request.getRegistrationId());
            entity.setVisitId(request.getVisitId());
            entity.setCreatedAt(LocalDateTime.now());
        }
        if (request.getVisitId() != null) entity.setVisitId(request.getVisitId());
        if (request.getPreTriageSummary() != null) entity.setPreTriageSummary(request.getPreTriageSummary());
        if (request.getUploadedMediaAnalysis() != null) entity.setUploadedMediaAnalysis(request.getUploadedMediaAnalysis());
        if (request.getRiskFlags() != null) entity.setRiskFlags(request.getRiskFlags());
        if (request.getVoiceTranscriptUrl() != null) entity.setVoiceTranscriptUrl(request.getVoiceTranscriptUrl());
        if (request.getEmrAiDraft() != null) entity.setEmrAiDraft(request.getEmrAiDraft());
        if (request.getReportAiSummary() != null) entity.setReportAiSummary(request.getReportAiSummary());
        if (request.getPrescriptionAuditSnapshot() != null) entity.setPrescriptionAuditSnapshot(request.getPrescriptionAuditSnapshot());
        if (request.getPostVisitPlan() != null) entity.setPostVisitPlan(request.getPostVisitPlan());
        entity.setUpdatedAt(LocalDateTime.now());

        if (entity.getContextId() == null) {
            contextMapper.insert(entity);
        } else {
            contextMapper.updateById(entity);
        }
        return R.ok(toDto(entity));
    }

    private EncounterContextDto toDto(EncounterContextEntity e) {
        return EncounterContextDto.builder()
                .contextId(e.getContextId())
                .registrationId(e.getRegistrationId())
                .visitId(e.getVisitId())
                .patientId(e.getPatientId())
                .preTriageSummary(e.getPreTriageSummary())
                .uploadedMediaAnalysis(e.getUploadedMediaAnalysis())
                .riskFlags(e.getRiskFlags())
                .voiceTranscriptUrl(e.getVoiceTranscriptUrl())
                .emrAiDraft(e.getEmrAiDraft())
                .reportAiSummary(e.getReportAiSummary())
                .prescriptionAuditSnapshot(e.getPrescriptionAuditSnapshot())
                .postVisitPlan(e.getPostVisitPlan())
                .updatedAt(e.getUpdatedAt())
                .build();
    }
}
