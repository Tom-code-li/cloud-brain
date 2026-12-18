package com.cloudbrain.ai.core.service;

import com.cloudbrain.ai.core.config.AiCoreProperties;
import com.cloudbrain.ai.core.entity.AiCallLogEntity;
import com.cloudbrain.ai.core.mapper.AiCallLogMapper;
import com.cloudbrain.ai.core.privacy.PhiMaskingAdvisor;
import com.cloudbrain.ai.core.spi.AiToolProvider;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.cloudbrain.common.security.model.UserPrincipal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Unified Spring AI execution orchestrator with:
 * - Automatic PHI masking (PhiMaskingAdvisor)
 * - Auto-discovered @Tool providers + MCP ToolCallbackProviders
 * - Automatic ai_call_log persistence with real latency & token usage
 * - Transparent degraded fallback (degraded=true) when API key is unset or upstream fails
 */
@Slf4j
@Service
public class AiOrchestrator {

    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;
    private final PhiMaskingAdvisor phiMaskingAdvisor;
    private final List<AiToolProvider> toolProviders;
    private final ObjectProvider<ToolCallbackProvider> mcpToolCallbackProvider;
    private final AiCallLogMapper aiCallLogMapper;
    private final AiCoreProperties properties;
    private final String openAiApiKey;

    public AiOrchestrator(ObjectProvider<ChatClient.Builder> chatClientBuilderProvider,
                          PhiMaskingAdvisor phiMaskingAdvisor,
                          @Lazy List<AiToolProvider> toolProviders,
                          ObjectProvider<ToolCallbackProvider> mcpToolCallbackProvider,
                          AiCallLogMapper aiCallLogMapper,
                          AiCoreProperties properties,
                          @Value("${spring.ai.openai.api-key:}") String openAiApiKey) {
        this.chatClientBuilderProvider = chatClientBuilderProvider;
        this.phiMaskingAdvisor = phiMaskingAdvisor;
        this.toolProviders = toolProviders == null ? List.of() : toolProviders;
        this.mcpToolCallbackProvider = mcpToolCallbackProvider;
        this.aiCallLogMapper = aiCallLogMapper;
        this.properties = properties;
        this.openAiApiKey = openAiApiKey;
    }

    public AiExecutionResult executeText(String roleCode,
                                         String sceneCode,
                                         String businessType,
                                         Long businessId,
                                         Long patientId,
                                         String patientName,
                                         String systemPrompt,
                                         String userPrompt,
                                         boolean enableTools,
                                         Supplier<String> fallbackSupplier) {
        String traceId = UUID.randomUUID().toString().replace("-", "");
        LocalDateTime startedAt = LocalDateTime.now();
        long startMillis = System.currentTimeMillis();

        if (!hasRealApiKey()) {
            String fallback = fallbackSupplier != null ? fallbackSupplier.get() : "AI 服务当前处于无密钥本地降级模式，请配置 DASHSCOPE_API_KEY。";
            long latency = System.currentTimeMillis() - startMillis;
            saveLogSafely(traceId, roleCode, sceneCode, businessType, businessId, patientId,
                    userPrompt, fallback, "degraded-fallback", 0, 0, latency, "降级成功", null, startedAt);
            return new AiExecutionResult(traceId, fallback, "degraded-fallback", true, latency);
        }

        try {
            ChatClient.Builder builder = chatClientBuilderProvider.getIfAvailable();
            if (builder == null) {
                throw new IllegalStateException("ChatClient.Builder bean is unavailable");
            }
            ChatClient client = builder.clone().defaultAdvisors(phiMaskingAdvisor).build();
            var promptSpec = client.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .advisors(spec -> {
                        if (patientName != null && !patientName.isBlank()) {
                            spec.param(PhiMaskingAdvisor.CTX_PATIENT_NAME, patientName);
                        }
                    });

            if (enableTools && !toolProviders.isEmpty()) {
                promptSpec = promptSpec.tools(toolProviders.toArray());
            }
            if (enableTools) {
                ToolCallbackProvider mcp = mcpToolCallbackProvider.getIfAvailable();
                if (mcp != null) {
                    promptSpec = promptSpec.toolCallbacks(mcp);
                }
            }

            ChatResponse response = promptSpec.call().chatResponse();
            String content = response != null && response.getResult() != null && response.getResult().getOutput() != null
                    ? response.getResult().getOutput().getText()
                    : "";

            int promptTokens = 0;
            int completionTokens = 0;
            if (response != null && response.getMetadata() != null && response.getMetadata().getUsage() != null) {
                var usage = response.getMetadata().getUsage();
                promptTokens = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
                completionTokens = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
            }

            long latency = System.currentTimeMillis() - startMillis;
            saveLogSafely(traceId, roleCode, sceneCode, businessType, businessId, patientId,
                    userPrompt, content, properties.getChatModel(), promptTokens, completionTokens, latency, "成功", null, startedAt);
            return new AiExecutionResult(traceId, content, properties.getChatModel(), false, latency);
        } catch (Exception ex) {
            long latency = System.currentTimeMillis() - startMillis;
            log.error("Spring AI call failed [traceId={}, scene={}]: {}", traceId, sceneCode, ex.getMessage());
            saveLogSafely(traceId, roleCode, sceneCode, businessType, businessId, patientId,
                    userPrompt, null, properties.getChatModel(), 0, 0, latency, "失败", ex.getMessage(), startedAt);
            if (properties.isMockFallback() && fallbackSupplier != null) {
                return new AiExecutionResult(traceId, fallbackSupplier.get(), "degraded-fallback", true, latency);
            }
            throw ex;
        }
    }

    public boolean hasRealApiKey() {
        return openAiApiKey != null
                && !openAiApiKey.isBlank()
                && !openAiApiKey.startsWith("sk-placeholder")
                && !"CHANGE_ME".equalsIgnoreCase(openAiApiKey);
    }

    private void saveLogSafely(String traceId, String roleCode, String sceneCode, String businessType,
                               Long businessId, Long patientId, String prompt, String response,
                               String modelName, int promptTokens, int completionTokens, long latencyMs,
                               String status, String errorMsg, LocalDateTime startedAt) {
        try {
            UserPrincipal principal = UserContextHolder.get();
            AiCallLogEntity entity = new AiCallLogEntity();
            entity.setTraceId(traceId);
            entity.setUserId(principal != null ? principal.userId() : null);
            entity.setDoctorId(principal != null ? principal.doctorId() : null);
            entity.setPatientId(patientId != null ? patientId : (principal != null ? principal.patientId() : null));
            entity.setRoleCode(roleCode);
            entity.setSceneCode(sceneCode);
            entity.setBusinessType(businessType);
            entity.setBusinessId(businessId);
            entity.setPrompt(prompt);
            entity.setResponse(response);
            entity.setModelName(modelName);
            entity.setApiKeyRef(properties.getProvider());
            entity.setPromptTokens(promptTokens);
            entity.setCompletionTokens(completionTokens);
            entity.setLatencyMs(latencyMs);
            entity.setStatus(status);
            entity.setChangedBusinessStatus(false);
            entity.setErrorMessage(errorMsg);
            entity.setStartedAt(startedAt);
            entity.setCompletedAt(LocalDateTime.now());
            aiCallLogMapper.insert(entity);
        } catch (Exception ex) {
            log.warn("Failed to persist ai_call_log [traceId={}]: {}", traceId, ex.getMessage());
        }
    }

    public record AiExecutionResult(
            String traceId,
            String content,
            String modelName,
            boolean degraded,
            long latencyMs
    ) {
    }
}
