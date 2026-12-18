package com.cloudbrain.ai.emr;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudbrain.ai.core.entity.EncounterContextEntity;
import com.cloudbrain.ai.core.mapper.EncounterContextMapper;
import com.cloudbrain.ai.core.service.AiOrchestrator;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.core.exception.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Track B Core AI Service:
 * 1. Voice/Dialogue -> Structured EMR extraction (Paraformer ASR + Spring AI BeanOutputConverter + Source Quote Attribution)
 * 2. Post-report comprehensive clinical analysis (aggregating exam_result_feature + lab_result_item, filtering drafts)
 * 3. Unified outpatient clinical suggestions routed through AiOrchestrator (PHI masking + ai_call_log + degraded fallback)
 */
@Slf4j
@Service
public class EmrAiService {

    private static final Set<String> EMPTY_HISTORY_VALUES = Set.of(
        "无", "暂无", "否认", "无特殊", "无明显异常", "无药物过敏史", "无过敏史", "无既往病史", "既往体健", "none", "null", "n/a", "-"
    );

    private static final Set<String> ABNORMAL_FLAGS = Set.of(
        "ABNORMAL", "HIGH", "LOW", "CRITICAL", "POSITIVE", "异常", "偏高", "偏低", "危急", "阳性"
    );

    private final AiOrchestrator orchestrator;
    private final EmrMediaStorageService mediaStorageService;
    private final EmrAsrService asrService;
    private final EmrRuleFallbackExtractor fallbackExtractor;
    private final EmrClinicalDataRepository clinicalDataRepository;
    private final ObjectProvider<EncounterContextMapper> encounterContextMapperProvider;
    private final ObjectMapper objectMapper;

    public EmrAiService(AiOrchestrator orchestrator,
                        EmrMediaStorageService mediaStorageService,
                        EmrAsrService asrService,
                        EmrRuleFallbackExtractor fallbackExtractor,
                        EmrClinicalDataRepository clinicalDataRepository,
                        ObjectProvider<EncounterContextMapper> encounterContextMapperProvider,
                        ObjectMapper objectMapper) {
        this.orchestrator = orchestrator;
        this.mediaStorageService = mediaStorageService;
        this.asrService = asrService;
        this.fallbackExtractor = fallbackExtractor;
        this.clinicalDataRepository = clinicalDataRepository;
        this.encounterContextMapperProvider = encounterContextMapperProvider;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> voiceToEmr(MultipartFile audioFile,
                                          String dialogueInput,
                                          Long registrationId,
                                          Long visitId,
                                          Long patientId,
                                          String patientName) {
        String voiceTranscriptUrl = null;
        boolean asrDegraded = false;
        String asrModel = null;
        String resolvedDialogue = dialogueInput == null ? "" : dialogueInput.trim();

        if (audioFile != null && !audioFile.isEmpty()) {
            EmrMediaStorageService.StoredAudioResult stored = mediaStorageService.storeAudio(audioFile, visitId);
            if (stored != null) {
                voiceTranscriptUrl = stored.url();
                EmrAsrService.AsrResult asrResult = asrService.transcribe(
                    stored.bytes(), audioFile.getOriginalFilename(), stored.contentType());
                asrDegraded = asrResult.degraded();
                asrModel = asrResult.modelName();
                if (!StringUtils.hasText(resolvedDialogue)) {
                    resolvedDialogue = asrResult.transcript();
                } else if (StringUtils.hasText(asrResult.transcript()) && !asrResult.degraded()) {
                    resolvedDialogue = resolvedDialogue + "\n" + asrResult.transcript();
                }
            }
        }

        if (!StringUtils.hasText(resolvedDialogue)) {
            throw new BusinessException(400, "请上传诊疗录音或提供医患对话文本");
        }

        BeanOutputConverter<EmrStructuredDraft> converter = new BeanOutputConverter<>(EmrStructuredDraft.class);
        EmrStructuredDraft ruleFallbackDraft = fallbackExtractor.extractFromDialogue(resolvedDialogue);
        String fallbackJson = writeJsonSafely(ruleFallbackDraft);

        String systemPrompt = """
            你是三甲医院资深门诊电子病历助手。请严格根据医患对话文本抽取结构化电子病历草稿。
            要求：
            1. 必须输出严格符合下方 JSON Schema 的纯 JSON，不要附加解释文字；
            2. 每个字段必须包含 value（规范医学表述）、sourceQuote（直接截取自输入对话中的原始句子，不得改写）、confidence（HIGH / MEDIUM / LOW）；
            3. 若对话未提及某项信息，value 写明“未提及，请医生核对”，sourceQuote 为空字符串，confidence 必须标为 LOW；
            4. 绝不能捏造对话中不存在的体征或过敏史。
            """ + "\n" + converter.getFormat();

        AiOrchestrator.AiExecutionResult execResult = orchestrator.executeText(
            "OUTPATIENT_AI",
            DomainStatuses.AiSceneCode.EMR_VOICE_EXTRACT,
            "OUTPATIENT_VISIT",
            visitId,
            patientId,
            resolvePatientName(patientId, patientName),
            systemPrompt,
            resolvedDialogue,
            false,
            () -> fallbackJson
        );

        EmrStructuredDraft parsedDraft = parseDraft(converter, execResult.content(), ruleFallbackDraft);
        parsedDraft.normalize();
        fallbackExtractor.alignQuotes(parsedDraft, resolvedDialogue);

        String draftJson = writeJsonSafely(parsedDraft);
        upsertEncounterContext(registrationId, visitId, patientId, voiceTranscriptUrl, draftJson, null);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("traceId", execResult.traceId());
        result.put("modelName", execResult.modelName());
        result.put("degraded", execResult.degraded() || asrDegraded);
        result.put("asrDegraded", asrDegraded);
        if (asrModel != null) {
            result.put("asrModel", asrModel);
        }
        result.put("voiceTranscriptUrl", voiceTranscriptUrl);
        result.put("dialogue", resolvedDialogue);
        result.put("draft", parsedDraft);
        result.put("lowConfidenceFields", parsedDraft.lowConfidenceFields());
        return result;
    }

    public Map<String, Object> analyzePostReport(Map<String, Object> payload) {
        Long patientId = toLong(payload.get("patientId"));
        Long visitId = toLong(payload.get("visitId"));
        Long registrationId = toLong(payload.get("registrationId"));
        Long orderId = toLong(payload.get("orderId"));
        Long reportId = toLong(payload.get("reportId"));

        EmrClinicalDataRepository.PatientSnapshot patient = clinicalDataRepository.loadPatient(patientId);
        String patientName = firstNonBlank(
            toStringVal(payload.get("patientName")),
            patient == null ? null : patient.getPatientName()
        );
        String allergyHistory = firstNonBlank(
            toStringVal(payload.get("allergyHistory")),
            patient == null ? null : patient.getAllergyHistory()
        );
        String pastHistory = firstNonBlank(
            toStringVal(payload.get("pastHistory")),
            patient == null ? null : patient.getPastHistory()
        );

        List<EmrClinicalDataRepository.PublishedReportSnapshot> reports = new ArrayList<>(
            clinicalDataRepository.loadPublishedReports(patientId, visitId, orderId, reportId)
        );
        if (reports.isEmpty()) {
            reports.addAll(extractInlinePublishedReports(payload.get("reports")));
        }
        // Strictly filter out any draft report
        reports.removeIf(r -> DomainStatuses.ExamReportStatus.DRAFT.equals(r.getStatus()));
        if (reports.isEmpty()) {
            throw new BusinessException(404, "暂无已发布的检查/检验报告，无法生成诊中综合解读");
        }

        List<String> abnormalMetrics = new ArrayList<>();
        List<String> evidence = new ArrayList<>();
        List<String> summaryLines = new ArrayList<>();

        for (EmrClinicalDataRepository.PublishedReportSnapshot report : reports) {
            StringBuilder line = new StringBuilder();
            line.append("【").append(firstNonBlank(report.getItemName(), report.getReportType(), "检查/检验")).append("】");
            if (StringUtils.hasText(report.getFindings())) {
                line.append("所见：").append(report.getFindings()).append("；");
            }
            if (StringUtils.hasText(report.getConclusion())) {
                line.append("结论：").append(report.getConclusion());
            }
            summaryLines.add(line.toString());
            evidence.add("报告 " + firstNonBlank(report.getReportNo(), String.valueOf(report.getReportId())) + "：" + line);

            if (report.getMetrics() != null) {
                for (EmrClinicalDataRepository.StructuredMetric metric : report.getMetrics()) {
                    String formatted = formatMetric(metric);
                    if (isAbnormalFlag(metric.getAbnormalFlag())) {
                        abnormalMetrics.add(formatted);
                    }
                    evidence.add("结构化指标：" + formatted);
                }
            }
        }

        List<String> riskFlags = new ArrayList<>();
        if (hasMeaningfulHistory(allergyHistory)) {
            riskFlags.add("明确过敏史（" + allergyHistory.trim() + "），处方用药需严格规避交叉过敏风险");
        }
        if (hasMeaningfulHistory(pastHistory)) {
            riskFlags.add("基础既往史（" + pastHistory.trim() + "）需纳入抗感染及对症用药考量");
        }
        if (!abnormalMetrics.isEmpty()) {
            riskFlags.add("发现 " + abnormalMetrics.size() + " 项异常检查/检验指标，请结合临床症状重点复核");
        }

        String defaultDiagnosis = reports.stream()
            .map(EmrClinicalDataRepository.PublishedReportSnapshot::getConclusion)
            .filter(StringUtils::hasText)
            .findFirst()
            .orElse("请结合异常检查检验指标进一步明确临床诊断");
        String defaultSummary = String.join("\n", summaryLines)
            + (abnormalMetrics.isEmpty() ? "" : "\n异常指标汇总：" + String.join("；", abnormalMetrics));
        String defaultPlan = buildPostReportPlan(abnormalMetrics, allergyHistory);
        List<String> defaultDrugs = buildSafeDrugSuggestions(defaultDiagnosis, allergyHistory);

        Map<String, Object> fallbackPayload = new LinkedHashMap<>();
        fallbackPayload.put("reportSummary", defaultSummary);
        fallbackPayload.put("diagnosisDraft", defaultDiagnosis);
        fallbackPayload.put("planDraft", defaultPlan);
        fallbackPayload.put("drugSuggestions", defaultDrugs);
        fallbackPayload.put("examSuggestions", List.of("结合治疗反应复查异常指标"));
        fallbackPayload.put("riskFlags", riskFlags);

        String userPrompt = "患者性别：" + (patient == null ? "未知" : firstNonBlank(patient.getGender(), "未知"))
            + "\n过敏史：" + (hasMeaningfulHistory(allergyHistory) ? allergyHistory : "无")
            + "\n既往史：" + (hasMeaningfulHistory(pastHistory) ? pastHistory : "无")
            + "\n已发布报告及结构化指标：\n" + String.join("\n", evidence);

        String systemPrompt = """
            你是三甲医院门诊临床辅助决策专家。请基于已发布的检查检验报告与结构化数值指标（严禁凭空编造指标），输出严格 JSON：
            {"reportSummary":"综合解读","diagnosisDraft":"建议确诊结论","planDraft":"处置与随访计划","drugSuggestions":["用药方向1"],"examSuggestions":["复查建议1"],"riskFlags":["风险提示1"]}
            注意：若患者过敏史为“无”，禁止提示过敏风险；若存在明确过敏史（如青霉素过敏），必须提示规避对应药物。
            """;

        AiOrchestrator.AiExecutionResult execResult = orchestrator.executeText(
            "OUTPATIENT_AI",
            DomainStatuses.AiSceneCode.EMR_POST_REPORT_ANALYSIS,
            "EXAM_LAB_REPORT",
            reportId != null ? reportId : visitId,
            patientId,
            patientName,
            systemPrompt,
            userPrompt,
            false,
            () -> writeJsonSafely(fallbackPayload)
        );

        Map<String, Object> parsed = parseJsonMapWithFallback(execResult.content(), fallbackPayload);
        String finalSummary = firstNonBlank(toStringVal(parsed.get("reportSummary")), defaultSummary);
        String finalDiagnosis = firstNonBlank(toStringVal(parsed.get("diagnosisDraft")), defaultDiagnosis);
        String finalPlan = firstNonBlank(toStringVal(parsed.get("planDraft")), defaultPlan);
        List<String> finalDrugs = toStringList(parsed.get("drugSuggestions"), defaultDrugs);
        List<String> finalExams = toStringList(parsed.get("examSuggestions"), List.of("结合临床进展必要时复查"));
        List<String> finalRisks = toStringList(parsed.get("riskFlags"), riskFlags);

        // Guardrail: never allow false allergy warning when patient allergy history is empty/"无"
        if (!hasMeaningfulHistory(allergyHistory)) {
            finalRisks = finalRisks.stream()
                .filter(flag -> !flag.contains("过敏史") || flag.contains("无"))
                .toList();
        }

        upsertEncounterContext(registrationId, visitId, patientId, null, null, finalSummary);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sceneCode", DomainStatuses.AiSceneCode.EMR_POST_REPORT_ANALYSIS);
        result.put("traceId", execResult.traceId());
        result.put("modelName", execResult.modelName());
        result.put("degraded", execResult.degraded());
        result.put("reportSummary", finalSummary);
        result.put("diagnosisDraft", finalDiagnosis);
        result.put("planDraft", finalPlan);
        result.put("drugSuggestions", finalDrugs);
        result.put("examSuggestions", finalExams);
        result.put("riskFlags", finalRisks);
        result.put("abnormalMetrics", abnormalMetrics);
        result.put("evidence", evidence);
        return result;
    }

    /**
     * Unified compatibility & upgraded handler for POST /api/ai/outpatient/suggestions
     * so frontend calls routed via cloud-gateway (/api/ai/** -> service-ai) run cleanly
     * with PHI masking, ai_call_log audit, and structured symptom-aware recommendations.
     */
    public Map<String, Object> generateOutpatientSuggestion(Map<String, Object> payload) {
        String sceneCode = firstNonBlank(toStringVal(payload.get("sceneCode")), "OUTPATIENT_INITIAL_SUGGESTION");
        if ("OUTPATIENT_POST_REPORT_SUGGESTION".equalsIgnoreCase(sceneCode)
            || DomainStatuses.AiSceneCode.EMR_POST_REPORT_ANALYSIS.equalsIgnoreCase(sceneCode)) {
            return analyzePostReport(payload);
        }

        Long patientId = toLong(payload.get("patientId"));
        Long visitId = toLong(payload.get("visitId"));
        EmrClinicalDataRepository.PatientSnapshot patient = clinicalDataRepository.loadPatient(patientId);
        List<String> recentDiagnoses = clinicalDataRepository.loadRecentDiagnoses(patientId);

        String chiefComplaint = toStringVal(payload.get("currentChiefComplaint"));
        String presentIllness = toStringVal(payload.get("currentPresentIllness"));
        String physicalExam = toStringVal(payload.get("currentPhysicalExam"));
        String currentDiagnosis = toStringVal(payload.get("currentDiagnosis"));
        String allergyHistory = firstNonBlank(
            toStringVal(payload.get("allergyHistory")),
            patient == null ? null : patient.getAllergyHistory()
        );
        String pastHistory = firstNonBlank(
            toStringVal(payload.get("pastHistory")),
            patient == null ? null : patient.getPastHistory()
        );

        Map<String, Object> fallbackBlock = buildInitialSuggestionFallback(
            sceneCode, chiefComplaint, presentIllness, physicalExam, currentDiagnosis, allergyHistory, pastHistory, recentDiagnoses
        );

        String userPrompt = "主诉：" + firstNonBlank(chiefComplaint, "未填")
            + "\n现病史：" + firstNonBlank(presentIllness, "未填")
            + "\n体格检查：" + firstNonBlank(physicalExam, "未填")
            + "\n医生初步判断：" + firstNonBlank(currentDiagnosis, "未填")
            + "\n过敏史：" + (hasMeaningfulHistory(allergyHistory) ? allergyHistory : "无")
            + "\n既往史：" + (hasMeaningfulHistory(pastHistory) ? pastHistory : "无");

        String systemPrompt = """
            你是医院门诊医生初诊辅助助手。请根据患者主诉、现病史、查体与既往史输出严格 JSON：
            {"backgroundSummary":"病历要点总结","diagnosisDraft":"首要建议诊断","planDraft":"初步处理建议","possibleDiagnoses":[{"name":"诊断名","reason":"依据"}],"examSuggestions":["血常规"],"examRecommendations":[{"type":"检验或检查","name":"项目名","reason":"目的"}],"drugSuggestions":[],"riskFlags":["风险提示"]}
            若过敏史为“无”，禁止提示过敏风险。
            """;

        AiOrchestrator.AiExecutionResult execResult = orchestrator.executeText(
            "OUTPATIENT_AI",
            DomainStatuses.AiSceneCode.EMR_INITIAL_SUGGESTION,
            "OUTPATIENT_VISIT",
            visitId,
            patientId,
            patient == null ? null : patient.getPatientName(),
            systemPrompt,
            userPrompt,
            false,
            () -> writeJsonSafely(fallbackBlock)
        );

        Map<String, Object> parsed = parseJsonMapWithFallback(execResult.content(), fallbackBlock);
        Map<String, Object> result = new LinkedHashMap<>(fallbackBlock);
        result.putAll(parsed);
        result.put("sceneCode", sceneCode);
        result.put("traceId", execResult.traceId());
        result.put("modelName", execResult.modelName());
        result.put("degraded", execResult.degraded());
        return result;
    }

    private Map<String, Object> buildInitialSuggestionFallback(String sceneCode,
                                                               String chiefComplaint,
                                                               String presentIllness,
                                                               String physicalExam,
                                                               String currentDiagnosis,
                                                               String allergyHistory,
                                                               String pastHistory,
                                                               List<String> recentDiagnoses) {
        String combined = (chiefComplaint + " " + presentIllness + " " + physicalExam + " " + currentDiagnosis).trim();
        String primaryDiag;
        List<Map<String, String>> possibleDiagnoses = new ArrayList<>();
        List<Map<String, String>> examRecs = new ArrayList<>();

        if (combined.contains("胸痛") || combined.contains("胸闷") || combined.contains("心悸")) {
            primaryDiag = firstNonBlank(currentDiagnosis, "胸闷/胸痛待查（冠心病待排）");
            possibleDiagnoses.add(Map.of("name", primaryDiag, "reason", "主诉提示心血管相关症状，需优先评估心肌缺血与心律失常。"));
            possibleDiagnoses.add(Map.of("name", "高血压性心脏病 / 急性冠脉综合征排查", "reason", "建议结合血压、心电图及心肌酶学指标进一步鉴别。"));
            examRecs.add(Map.of("type", "检查", "name", "12导联心电图", "reason", "排查心肌缺血、ST-T 改变及心律失常"));
            examRecs.add(Map.of("type", "检验", "name", "心肌酶谱 / 肌钙蛋白", "reason", "鉴别急性心肌损伤"));
            examRecs.add(Map.of("type", "检验", "name", "血脂四项 + 血糖", "reason", "评估心血管危险因素"));
        } else if (combined.contains("腹痛") || combined.contains("腹泻") || combined.contains("恶心") || combined.contains("呕吐")) {
            primaryDiag = firstNonBlank(currentDiagnosis, "急性胃肠炎待排");
            possibleDiagnoses.add(Map.of("name", primaryDiag, "reason", "主诉表现为消化道急性症状。"));
            possibleDiagnoses.add(Map.of("name", "消化性溃疡 / 急腹症鉴别", "reason", "若伴明显压痛反跳痛需警惕急腹症。"));
            examRecs.add(Map.of("type", "检验", "name", "血常规", "reason", "评估感染与炎症反应"));
            examRecs.add(Map.of("type", "检验", "name", "粪便常规", "reason", "鉴别感染性腹泻"));
            examRecs.add(Map.of("type", "检查", "name", "腹部彩超", "reason", "排查胆道及腹腔脏器病变"));
        } else if (combined.contains("多饮") || combined.contains("多尿") || combined.contains("血糖")) {
            primaryDiag = firstNonBlank(currentDiagnosis, "2型糖尿病（血糖控制评估）");
            possibleDiagnoses.add(Map.of("name", primaryDiag, "reason", "提示血糖代谢异常或糖尿病随访需求。"));
            examRecs.add(Map.of("type", "检验", "name", "空腹血糖 + 糖化血红蛋白", "reason", "评估即时与近3个月血糖控制水平"));
            examRecs.add(Map.of("type", "检验", "name", "尿常规 + 肾功能", "reason", "筛查糖尿病肾病及酮体"));
        } else {
            primaryDiag = firstNonBlank(currentDiagnosis, "急性上呼吸道感染");
            possibleDiagnoses.add(Map.of("name", primaryDiag, "reason", "结合主诉与现病史提示急性呼吸道感染可能。"));
            possibleDiagnoses.add(Map.of("name", "早期社区获得性肺炎待排", "reason", "如持续高热或肺部听诊异常需影像学排查。"));
            examRecs.add(Map.of("type", "检验", "name", "血常规", "reason", "辅助判断细菌或病毒感染倾向"));
            examRecs.add(Map.of("type", "检验", "name", "C反应蛋白", "reason", "评估炎症活动度"));
            examRecs.add(Map.of("type", "检查", "name", "胸部DR正位片", "reason", "排查肺部炎性渗出影"));
        }

        List<String> riskFlags = new ArrayList<>();
        if (hasMeaningfulHistory(allergyHistory)) {
            riskFlags.add("存在过敏史（" + allergyHistory.trim() + "），处方开具时需重点核查");
        }
        if (hasMeaningfulHistory(pastHistory)) {
            riskFlags.add("合并既往史（" + pastHistory.trim() + "），建议纳入综合评估");
        }
        if (!recentDiagnoses.isEmpty()) {
            riskFlags.add("既往诊断参考：" + String.join("、", recentDiagnoses));
        }

        List<String> evidence = List.of(
            "主诉：" + firstNonBlank(chiefComplaint, "无"),
            "现病史：" + firstNonBlank(presentIllness, "无"),
            "体格检查：" + firstNonBlank(physicalExam, "无"),
            "过敏史：" + (hasMeaningfulHistory(allergyHistory) ? allergyHistory.trim() : "无"),
            "既往史：" + (hasMeaningfulHistory(pastHistory) ? pastHistory.trim() : "无")
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sceneCode", sceneCode);
        result.put("backgroundSummary", "已结合主诉、现病史、查体与既往过敏史生成诊中辅助建议。");
        result.put("diagnosisDraft", primaryDiag);
        result.put("planDraft", "建议先完善推荐检查检验项目，明确病因后个体化开具处方。");
        result.put("possibleDiagnoses", possibleDiagnoses);
        result.put("examSuggestions", examRecs.stream().map(m -> m.get("name")).toList());
        result.put("examRecommendations", examRecs);
        result.put("drugSuggestions", List.of());
        result.put("riskFlags", riskFlags);
        result.put("evidence", evidence);
        return result;
    }

    private EmrStructuredDraft parseDraft(BeanOutputConverter<EmrStructuredDraft> converter,
                                          String rawContent,
                                          EmrStructuredDraft fallback) {
        if (!StringUtils.hasText(rawContent)) {
            return fallback;
        }
        String cleaned = stripCodeFence(rawContent);
        try {
            EmrStructuredDraft converted = converter.convert(cleaned);
            if (converted != null) {
                return converted;
            }
        } catch (Exception ex) {
            log.debug("BeanOutputConverter failed, retrying Jackson parse: {}", ex.getMessage());
        }
        try {
            return objectMapper.readValue(cleaned, EmrStructuredDraft.class);
        } catch (Exception ex) {
            log.warn("Failed to parse LLM EMR JSON, falling back to local clinical rule extraction: {}", ex.getMessage());
            return fallback;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonMapWithFallback(String rawContent, Map<String, Object> fallback) {
        if (!StringUtils.hasText(rawContent)) {
            return fallback;
        }
        String cleaned = stripCodeFence(rawContent);
        try {
            JsonNode node = objectMapper.readTree(cleaned);
            if (node.isObject()) {
                return objectMapper.convertValue(node, LinkedHashMap.class);
            }
        } catch (Exception ex) {
            log.debug("Failed to parse JSON response map, using structured fallback: {}", ex.getMessage());
        }
        return fallback;
    }

    @SuppressWarnings("unchecked")
    private List<EmrClinicalDataRepository.PublishedReportSnapshot> extractInlinePublishedReports(Object rawReports) {
        if (!(rawReports instanceof List<?> list)) {
            return List.of();
        }
        List<EmrClinicalDataRepository.PublishedReportSnapshot> snapshots = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String status = toStringVal(map.get("status"));
            if (DomainStatuses.ExamReportStatus.DRAFT.equals(status)) {
                continue;
            }
            List<EmrClinicalDataRepository.StructuredMetric> metrics = new ArrayList<>();
            if (map.get("examFeatures") instanceof List<?> features) {
                for (Object fObj : features) {
                    if (fObj instanceof Map<?, ?> f) {
                        metrics.add(EmrClinicalDataRepository.StructuredMetric.builder()
                            .category("EXAM_FEATURE")
                            .name(toStringVal(f.get("featureName")))
                            .value(toStringVal(f.get("featureValue")))
                            .unit(toStringVal(f.get("unit")))
                            .abnormalFlag(toStringVal(f.get("abnormalFlag")))
                            .build());
                    }
                }
            }
            if (map.get("labResultItems") instanceof List<?> labs) {
                for (Object lObj : labs) {
                    if (lObj instanceof Map<?, ?> l) {
                        metrics.add(EmrClinicalDataRepository.StructuredMetric.builder()
                            .category("LAB_ITEM")
                            .name(toStringVal(l.get("indicatorName")))
                            .value(toStringVal(l.get("resultValue")))
                            .unit(toStringVal(l.get("unit")))
                            .referenceRange(toStringVal(l.get("referenceRange")))
                            .abnormalFlag(toStringVal(l.get("abnormalFlag")))
                            .build());
                    }
                }
            }
            snapshots.add(EmrClinicalDataRepository.PublishedReportSnapshot.builder()
                .reportId(toLong(map.get("reportId")))
                .orderId(toLong(map.get("orderId")))
                .reportNo(toStringVal(map.get("reportNo")))
                .reportType(toStringVal(map.get("reportType")))
                .itemName(toStringVal(map.get("itemName")))
                .findings(toStringVal(map.get("findings")))
                .conclusion(toStringVal(map.get("conclusion")))
                .status(firstNonBlank(status, DomainStatuses.ExamReportStatus.PUBLISHED))
                .metrics(metrics)
                .build());
        }
        return snapshots;
    }

    private void upsertEncounterContext(Long registrationId,
                                        Long visitId,
                                        Long patientId,
                                        String voiceTranscriptUrl,
                                        String emrAiDraftJson,
                                        String reportAiSummary) {
        EncounterContextMapper mapper = encounterContextMapperProvider == null
            ? null
            : encounterContextMapperProvider.getIfAvailable();
        if (mapper == null || (visitId == null && registrationId == null)) {
            return;
        }
        try {
            EncounterContextEntity entity = null;
            if (visitId != null) {
                entity = mapper.selectOne(new LambdaQueryWrapper<EncounterContextEntity>()
                    .eq(EncounterContextEntity::getVisitId, visitId)
                    .orderByDesc(EncounterContextEntity::getUpdatedAt)
                    .last("LIMIT 1"));
            }
            if (entity == null && registrationId != null) {
                entity = mapper.selectOne(new LambdaQueryWrapper<EncounterContextEntity>()
                    .eq(EncounterContextEntity::getRegistrationId, registrationId)
                    .orderByDesc(EncounterContextEntity::getUpdatedAt)
                    .last("LIMIT 1"));
            }
            LocalDateTime now = LocalDateTime.now();
            if (entity == null) {
                if (patientId == null) {
                    return;
                }
                entity = new EncounterContextEntity();
                entity.setRegistrationId(registrationId);
                entity.setVisitId(visitId);
                entity.setPatientId(patientId);
                entity.setCreatedAt(now);
            }
            if (visitId != null) {
                entity.setVisitId(visitId);
            }
            if (StringUtils.hasText(voiceTranscriptUrl)) {
                entity.setVoiceTranscriptUrl(voiceTranscriptUrl);
            }
            if (StringUtils.hasText(emrAiDraftJson)) {
                entity.setEmrAiDraft(emrAiDraftJson);
            }
            if (StringUtils.hasText(reportAiSummary)) {
                entity.setReportAiSummary(reportAiSummary);
            }
            entity.setUpdatedAt(now);
            if (entity.getContextId() == null) {
                mapper.insert(entity);
            } else {
                mapper.updateById(entity);
            }
        } catch (Exception ex) {
            log.warn("Failed to persist encounter_context [visitId={}, regId={}]: {}", visitId, registrationId, ex.getMessage());
        }
    }

    private String resolvePatientName(Long patientId, String suppliedName) {
        if (StringUtils.hasText(suppliedName)) {
            return suppliedName.trim();
        }
        EmrClinicalDataRepository.PatientSnapshot snapshot = clinicalDataRepository.loadPatient(patientId);
        return snapshot == null ? null : snapshot.getPatientName();
    }

    private String formatMetric(EmrClinicalDataRepository.StructuredMetric m) {
        StringBuilder sb = new StringBuilder();
        sb.append(firstNonBlank(m.getName(), "指标")).append(" ").append(firstNonBlank(m.getValue(), "-"));
        if (StringUtils.hasText(m.getUnit())) {
            sb.append(" ").append(m.getUnit());
        }
        if (StringUtils.hasText(m.getReferenceRange())) {
            sb.append(" (参考 ").append(m.getReferenceRange()).append(")");
        }
        if (StringUtils.hasText(m.getAbnormalFlag())) {
            sb.append(" [").append(m.getAbnormalFlag()).append("]");
        }
        return sb.toString();
    }

    private boolean isAbnormalFlag(String flag) {
        if (!StringUtils.hasText(flag)) {
            return false;
        }
        return ABNORMAL_FLAGS.contains(flag.trim().toUpperCase(Locale.ROOT))
            || ABNORMAL_FLAGS.contains(flag.trim());
    }

    private String buildPostReportPlan(List<String> abnormalMetrics, String allergyHistory) {
        StringBuilder plan = new StringBuilder();
        if (!abnormalMetrics.isEmpty()) {
            plan.append("重点关注异常指标（").append(String.join("；", abnormalMetrics)).append("），结合临床体征明确诊断并制定针对性治疗方案。");
        } else {
            plan.append("当前检查检验结构化指标未见明显异常，建议结合症状随访观察。");
        }
        if (hasMeaningfulHistory(allergyHistory)) {
            plan.append("注意患者存在过敏史（").append(allergyHistory.trim()).append("），开方前务必执行智慧审方校验。");
        }
        return plan.toString();
    }

    private List<String> buildSafeDrugSuggestions(String diagnosis, String allergyHistory) {
        List<String> suggestions = new ArrayList<>();
        boolean penicillinAllergic = hasMeaningfulHistory(allergyHistory)
            && (allergyHistory.contains("青霉素") || allergyHistory.contains("阿莫西林"));
        if (diagnosis != null && (diagnosis.contains("肺炎") || diagnosis.contains("感染"))) {
            if (penicillinAllergic) {
                suggestions.add("规避青霉素/阿莫西林类，可评估大环内酯类（如阿奇霉素）或呼吸喹诺酮类抗感染");
            } else {
                suggestions.add("结合感染类型与药敏评估合理抗感染方案");
            }
            suggestions.add("发热/咳嗽明显时辅以解热镇痛与止咳祛痰对症治疗");
        } else {
            suggestions.add("结合确诊结论及智慧审方结果个体化选择安全药物");
        }
        return suggestions;
    }

    public static boolean hasMeaningfulHistory(String value) {
        if (!StringUtils.hasText(value)) {
            return false;
        }
        return !EMPTY_HISTORY_VALUES.contains(value.trim().toLowerCase(Locale.ROOT));
    }

    private String stripCodeFence(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                return trimmed.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return trimmed;
    }

    private String writeJsonSafely(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private List<String> toStringList(Object val, List<String> fallback) {
        if (val instanceof List<?> list) {
            List<String> out = list.stream()
                .map(item -> item == null ? "" : String.valueOf(item).trim())
                .filter(StringUtils::hasText)
                .toList();
            if (!out.isEmpty()) {
                return out;
            }
        }
        return fallback;
    }

    private Long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val instanceof String s && StringUtils.hasText(s)) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String toStringVal(Object val) {
        return val == null ? "" : String.valueOf(val).trim();
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (StringUtils.hasText(v)) {
                return v.trim();
            }
        }
        return "";
    }
}
