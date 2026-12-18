package com.cloudbrain.ai.core.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_call_log")
public class AiCallLogEntity {
    @TableId(type = IdType.AUTO)
    private Long callId;
    private String traceId;
    private Long userId;
    private Long doctorId;
    private Long patientId;
    private String roleCode;
    private String sceneCode;
    private String businessType;
    private Long businessId;
    private String prompt;
    private String response;
    private String modelName;
    private String apiKeyRef;
    private String toolCallsJson;
    private String ragSourcesJson;
    private Integer promptTokens;
    private Integer completionTokens;
    private Long latencyMs;
    private Boolean adopted;
    private String status;
    private Boolean changedBusinessStatus;
    private String errorMessage;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
}
