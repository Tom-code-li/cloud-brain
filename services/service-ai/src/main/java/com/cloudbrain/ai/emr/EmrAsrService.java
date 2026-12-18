package com.cloudbrain.ai.emr;

import com.cloudbrain.ai.core.config.AiCoreProperties;
import com.cloudbrain.ai.core.service.AiOrchestrator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Audio transcription service supporting Aliyun Bailian / OpenAI-compatible ASR endpoints
 * (default model: paraformer-v2), with transparent degraded fallback when API key is absent.
 */
@Slf4j
@Service
public class EmrAsrService {

    private static final String DEFAULT_SAMPLE_DIALOGUE =
        "医生：您好，请问今天哪里不舒服？\n"
            + "患者：医生您好，我反复咳嗽伴发热2天了，最高体温38.5度，咳少量黄痰，有点乏力。\n"
            + "医生：之前有吃过什么药吗？以前有什么慢性病或者药物过敏史吗？\n"
            + "患者：昨晚自己吃了一粒对乙酰氨基酚退烧，平时身体挺好没有高血压糖尿病，不过我对青霉素过敏。\n"
            + "医生：好的，我听一下肺部。双肺呼吸音偏粗，右下肺可闻及少许湿啰音，咽部轻度充血。\n"
            + "医生：目前考虑急性下呼吸道感染，社区获得性肺炎待排。先开血常规、C反应蛋白和胸部DR正位片进一步明确，注意避开青霉素类药物，多饮水休息。";

    private final AiOrchestrator orchestrator;
    private final AiCoreProperties properties;
    private final ObjectMapper objectMapper;
    private final String openAiBaseUrl;
    private final String openAiApiKey;

    public EmrAsrService(AiOrchestrator orchestrator,
                         AiCoreProperties properties,
                         ObjectMapper objectMapper,
                         @Value("${spring.ai.openai.base-url:https://dashscope.aliyuncs.com/compatible-mode}") String openAiBaseUrl,
                         @Value("${spring.ai.openai.api-key:}") String openAiApiKey) {
        this.orchestrator = orchestrator;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.openAiBaseUrl = openAiBaseUrl;
        this.openAiApiKey = openAiApiKey;
    }

    public AsrResult transcribe(byte[] audioBytes, String fileName, String contentType) {
        String model = StringUtils.hasText(properties.getAsrModel()) ? properties.getAsrModel() : "paraformer-v2";
        if (audioBytes == null || audioBytes.length == 0) {
            return new AsrResult("", model, false);
        }
        if (!orchestrator.hasRealApiKey()) {
            return new AsrResult(DEFAULT_SAMPLE_DIALOGUE, "degraded-asr-fallback", true);
        }

        try {
            String base = openAiBaseUrl.endsWith("/") ? openAiBaseUrl.substring(0, openAiBaseUrl.length() - 1) : openAiBaseUrl;
            String endpoint = base.endsWith("/v1") ? base + "/audio/transcriptions" : base + "/v1/audio/transcriptions";

            String safeName = StringUtils.hasText(fileName) ? fileName : "consultation.webm";
            ByteArrayResource resource = new ByteArrayResource(audioBytes) {
                @Override
                public String getFilename() {
                    return safeName;
                }
            };

            HttpHeaders fileHeaders = new HttpHeaders();
            fileHeaders.setContentType(MediaType.parseMediaType(
                StringUtils.hasText(contentType) ? contentType : "audio/webm"));

            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new HttpEntity<>(resource, fileHeaders));
            body.add("model", model);
            body.add("language", "zh");

            RestClient restClient = RestClient.builder().build();
            String raw = restClient.post()
                .uri(endpoint)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + openAiApiKey)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .retrieve()
                .body(String.class);

            String text = extractTranscriptText(raw);
            if (StringUtils.hasText(text)) {
                return new AsrResult(text.trim(), model, false);
            }
            throw new IllegalStateException("ASR endpoint returned empty text");
        } catch (Exception ex) {
            log.warn("ASR transcription failed (model={}), falling back to degraded sample dialogue: {}", model, ex.getMessage());
            if (properties.isMockFallback()) {
                return new AsrResult(DEFAULT_SAMPLE_DIALOGUE, "degraded-asr-fallback", true);
            }
            throw new IllegalStateException("语音转写服务暂不可用: " + ex.getMessage(), ex);
        }
    }

    private String extractTranscriptText(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node.has("text")) {
                return node.path("text").asText("");
            }
            if (node.has("output") && node.path("output").has("text")) {
                return node.path("output").path("text").asText("");
            }
            return raw;
        } catch (Exception ignored) {
            return raw;
        }
    }

    public record AsrResult(String transcript, String modelName, boolean degraded) {
    }
}
