package com.cloudbrain.ai.emr;

import com.cloudbrain.common.core.api.R;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * Track B Exclusive Package: com.cloudbrain.ai.emr
 * Provides AI EMR capabilities:
 * - POST /api/ai/emr/extract (structured EMR extraction from dialogue)
 * - POST /api/ai/emr/voice-to-emr (audio MultipartFile OR JSON dialogue -> Paraformer ASR + BeanOutputConverter + sourceQuote + confidence)
 * - POST /api/ai/emr/post-report-analysis (structured exam_result_feature + lab_result_item synthesis)
 */
@RestController
@RequestMapping("/api/ai/emr")
public class EmrAiController {

    private final EmrAiService emrAiService;

    public EmrAiController(EmrAiService emrAiService) {
        this.emrAiService = emrAiService;
    }

    @PostMapping("/extract")
    public R<Map<String, Object>> extractEmr(@RequestBody Map<String, Object> payload) {
        return R.ok(emrAiService.voiceToEmr(
            null,
            stringOrNull(payload.get("dialogue")),
            toLong(payload.get("registrationId")),
            toLong(payload.get("visitId")),
            toLong(payload.get("patientId")),
            stringOrNull(payload.get("patientName"))
        ));
    }

    @PostMapping(value = "/voice-to-emr", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Map<String, Object>> voiceToEmrMultipart(
            @RequestPart(value = "audio", required = false) MultipartFile audio,
            @RequestParam(value = "dialogue", required = false) String dialogue,
            @RequestParam(value = "registrationId", required = false) Long registrationId,
            @RequestParam(value = "visitId", required = false) Long visitId,
            @RequestParam(value = "patientId", required = false) Long patientId,
            @RequestParam(value = "patientName", required = false) String patientName) {
        return R.ok(emrAiService.voiceToEmr(audio, dialogue, registrationId, visitId, patientId, patientName));
    }

    @PostMapping(value = "/voice-to-emr", consumes = MediaType.APPLICATION_JSON_VALUE)
    public R<Map<String, Object>> voiceToEmrJson(@RequestBody Map<String, Object> payload) {
        return R.ok(emrAiService.voiceToEmr(
            null,
            stringOrNull(payload.get("dialogue")),
            toLong(payload.get("registrationId")),
            toLong(payload.get("visitId")),
            toLong(payload.get("patientId")),
            stringOrNull(payload.get("patientName"))
        ));
    }

    @PostMapping("/post-report-analysis")
    public R<Map<String, Object>> analyzePostReport(@RequestBody Map<String, Object> payload) {
        return R.ok(emrAiService.analyzePostReport(payload));
    }

    private Long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String stringOrNull(Object val) {
        return val == null ? null : String.valueOf(val);
    }
}
