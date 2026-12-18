package com.cloudbrain.ai.emr;

import com.cloudbrain.ai.core.config.AiCoreProperties;
import com.cloudbrain.ai.core.entity.EncounterContextEntity;
import com.cloudbrain.ai.core.mapper.AiCallLogMapper;
import com.cloudbrain.ai.core.mapper.EncounterContextMapper;
import com.cloudbrain.ai.core.privacy.PhiMaskingAdvisor;
import com.cloudbrain.ai.core.privacy.PhiMaskingService;
import com.cloudbrain.ai.core.service.AiOrchestrator;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmrAiControllerTest {

    private AiCallLogMapper aiCallLogMapper;
    private EncounterContextMapper encounterContextMapper;
    private EmrClinicalDataRepository clinicalDataRepository;
    private EmrAiController emrAiController;
    private OutpatientAiCompatController compatController;
    private EmrRuleFallbackExtractor extractor;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        aiCallLogMapper = mock(AiCallLogMapper.class);
        encounterContextMapper = mock(EncounterContextMapper.class);
        clinicalDataRepository = mock(EmrClinicalDataRepository.class);

        AiCoreProperties props = new AiCoreProperties();
        props.setMockFallback(true);
        props.setAsrModel("paraformer-v2");

        AiOrchestrator orchestrator = new AiOrchestrator(
            mock(ObjectProvider.class),
            new PhiMaskingAdvisor(new PhiMaskingService(), props),
            List.of(),
            mock(ObjectProvider.class),
            aiCallLogMapper,
            props,
            "sk-placeholder-mock-mode"
        );

        ObjectMapper objectMapper = new ObjectMapper();
        extractor = new EmrRuleFallbackExtractor();
        EmrMediaStorageService storageService = new EmrMediaStorageService("", "", "", "cloud-brain-medical");
        EmrAsrService asrService = new EmrAsrService(orchestrator, props, objectMapper, "https://dashscope.aliyuncs.com/compatible-mode", "sk-placeholder-mock-mode");

        ObjectProvider<EncounterContextMapper> contextMapperProvider = mock(ObjectProvider.class);
        when(contextMapperProvider.getIfAvailable()).thenReturn(encounterContextMapper);

        EmrAiService service = new EmrAiService(
            orchestrator,
            storageService,
            asrService,
            extractor,
            clinicalDataRepository,
            contextMapperProvider,
            objectMapper
        );
        emrAiController = new EmrAiController(service);
        compatController = new OutpatientAiCompatController(service);
    }

    @Test
    void voiceToEmrJsonExtractsStructuredFieldsWithExactSourceQuotesAndPersistsContext() {
        String dialogue = """
            医生：请问今天哪里不舒服？
            患者：我胸闷伴心悸3天了，上下楼梯时加重。
            患者：平时有高血压病史5年，对药物不过敏。
            医生：听诊心率92次/分，律齐，双肺未闻及明显啰音。
            医生：目前考虑胸闷待查，冠心病待排，先做心电图和心肌酶谱检查。
            """;

        R<Map<String, Object>> resp = emrAiController.voiceToEmrJson(Map.of(
            "visitId", 10L,
            "registrationId", 20L,
            "patientId", 30L,
            "dialogue", dialogue
        ));

        assertThat(resp.isSuccess()).isTrue();
        Map<String, Object> data = resp.getData();
        assertThat(data.get("degraded")).isEqualTo(true);

        EmrStructuredDraft draft = (EmrStructuredDraft) data.get("draft");
        assertThat(draft.getChiefComplaint().getValue()).contains("胸闷").contains("心悸").contains("3天");
        assertThat(dialogue).contains(draft.getChiefComplaint().getSourceQuote());
        assertThat(draft.getChiefComplaint().getConfidence()).isEqualTo("HIGH");

        assertThat(draft.getPastHistory().getValue()).contains("高血压");
        assertThat(draft.getAllergyHistory().getValue()).contains("否认");
        assertThat(draft.getPhysicalExam().getValue()).contains("心率92");
        assertThat(draft.getPreliminaryDiagnosis().getValue()).contains("冠心病");
        assertThat(draft.getTreatmentAdvice().getValue()).contains("心电图");

        ArgumentCaptor<EncounterContextEntity> ctxCaptor = ArgumentCaptor.forClass(EncounterContextEntity.class);
        verify(encounterContextMapper).insert(ctxCaptor.capture());
        assertThat(ctxCaptor.getValue().getVisitId()).isEqualTo(10L);
        assertThat(ctxCaptor.getValue().getEmrAiDraft()).contains("chiefComplaint");
    }

    @Test
    void voiceToEmrHandlesSingleLineMultiTurnDialogueWithoutNewlines() {
        String singleLine = "医生：您好，今天主要哪里不舒服？患者：反复咳嗽伴发热3天，最高体温38.5度，咳黄痰。既往高血压病史5年，青霉素过敏。医生：查体双肺呼吸音粗，右下肺可闻及少许湿啰音，初步考虑社区获得性肺炎。";
        EmrStructuredDraft draft = extractor.extractFromDialogue(singleLine);

        assertThat(draft.getChiefComplaint().getValue()).contains("咳嗽").contains("发热").contains("3天");
        assertThat(singleLine).contains(draft.getChiefComplaint().getSourceQuote());
        assertThat(draft.getPastHistory().getValue()).contains("高血压");
        assertThat(draft.getAllergyHistory().getValue()).contains("青霉素");
        assertThat(draft.getPhysicalExam().getValue()).contains("双肺呼吸音粗");
        assertThat(draft.getPreliminaryDiagnosis().getValue()).contains("社区获得性肺炎");
    }

    @Test
    void voiceToEmrMarksMissingFieldsAsLowConfidence() {
        String minimalDialogue = "患者：我今天头疼。";
        EmrStructuredDraft draft = extractor.extractFromDialogue(minimalDialogue);

        assertThat(draft.getAllergyHistory().getConfidence()).isEqualTo("LOW");
        assertThat(draft.getPastHistory().getConfidence()).isEqualTo("LOW");
        assertThat(draft.getPhysicalExam().getConfidence()).isEqualTo("LOW");
        assertThat(draft.lowConfidenceFields()).contains("allergyHistory", "pastHistory", "physicalExam");
    }

    @Test
    void voiceToEmrMultipartHandlesAudioUploadWithDegradedAsrFallback() {
        MockMultipartFile audio = new MockMultipartFile(
            "audio",
            "consult.webm",
            "audio/webm",
            "fake-audio-bytes".getBytes(StandardCharsets.UTF_8)
        );

        R<Map<String, Object>> resp = emrAiController.voiceToEmrMultipart(audio, null, 1L, 2L, 3L, "张晓雨");

        assertThat(resp.isSuccess()).isTrue();
        Map<String, Object> data = resp.getData();
        assertThat(data.get("degraded")).isEqualTo(true);
        assertThat(data.get("asrDegraded")).isEqualTo(true);
        assertThat(String.valueOf(data.get("voiceTranscriptUrl"))).contains("emr-audio/");
        EmrStructuredDraft draft = (EmrStructuredDraft) data.get("draft");
        assertThat(draft.getChiefComplaint().getValue()).contains("咳嗽");
        assertThat(draft.getAllergyHistory().getValue()).contains("青霉素");
    }

    @Test
    void postReportAnalysisAggregatesStructuredMetricsFiltersDraftsAndAvoidsFalseAllergyWarning() {
        when(clinicalDataRepository.loadPatient(2L)).thenReturn(
            EmrClinicalDataRepository.PatientSnapshot.builder()
                .patientId(2L)
                .patientName("刘建国")
                .gender("男")
                .allergyHistory("无")
                .pastHistory("高血压病史")
                .build()
        );
        when(clinicalDataRepository.loadPublishedReports(2L, 2L, null, null)).thenReturn(List.of(
            EmrClinicalDataRepository.PublishedReportSnapshot.builder()
                .reportId(10L)
                .reportNo("RPT-10")
                .itemName("血常规")
                .status("已发布")
                .findings("白细胞明显升高")
                .conclusion("提示细菌感染可能")
                .metrics(List.of(
                    EmrClinicalDataRepository.StructuredMetric.builder()
                        .category("LAB_ITEM")
                        .name("白细胞计数")
                        .value("13.2")
                        .unit("10^9/L")
                        .referenceRange("3.5-9.5")
                        .abnormalFlag("HIGH")
                        .build()
                ))
                .build(),
            EmrClinicalDataRepository.PublishedReportSnapshot.builder()
                .reportId(11L)
                .reportNo("RPT-DRAFT")
                .itemName("未发布草稿")
                .status("草稿")
                .findings("不应出现")
                .conclusion("不应出现")
                .build()
        ));

        R<Map<String, Object>> resp = emrAiController.analyzePostReport(Map.of(
            "patientId", 2L,
            "visitId", 2L
        ));

        assertThat(resp.isSuccess()).isTrue();
        Map<String, Object> data = resp.getData();
        assertThat(String.valueOf(data.get("reportSummary")))
            .contains("白细胞计数 13.2")
            .doesNotContain("不应出现");
        @SuppressWarnings("unchecked")
        List<String> risks = (List<String>) data.get("riskFlags");
        assertThat(risks).noneMatch(flag -> flag.contains("过敏"));
        @SuppressWarnings("unchecked")
        List<String> abnormal = (List<String>) data.get("abnormalMetrics");
        assertThat(abnormal).anyMatch(m -> m.contains("白细胞计数") && m.contains("HIGH"));
    }

    @Test
    void postReportAnalysisRejectsWhenOnlyDraftReportsExist() {
        when(clinicalDataRepository.loadPublishedReports(any(), any(), any(), any())).thenReturn(List.of());
        assertThatThrownBy(() -> emrAiController.analyzePostReport(Map.of(
            "patientId", 1L,
            "reports", List.of(Map.of("reportId", 99L, "status", "草稿", "findings", "draft"))
        ))).isInstanceOf(BusinessException.class)
            .hasMessageContaining("暂无已发布");
    }

    @Test
    void outpatientCompatControllerGeneratesSymptomAwareSuggestionsWithoutHardcodedUri() {
        when(clinicalDataRepository.loadPatient(2L)).thenReturn(
            EmrClinicalDataRepository.PatientSnapshot.builder()
                .patientId(2L)
                .patientName("刘建国")
                .allergyHistory("无")
                .pastHistory("高血压")
                .build()
        );
        when(clinicalDataRepository.loadRecentDiagnoses(2L)).thenReturn(List.of());

        R<Map<String, Object>> resp = compatController.generateSuggestion(Map.of(
            "sceneCode", "OUTPATIENT_INITIAL_SUGGESTION",
            "patientId", 2L,
            "visitId", 2L,
            "currentChiefComplaint", "反复胸闷、心悸2天"
        ));

        assertThat(resp.isSuccess()).isTrue();
        assertThat(String.valueOf(resp.getData().get("diagnosisDraft"))).contains("胸闷");
        assertThat(String.valueOf(resp.getData().get("examSuggestions"))).contains("心电图");
        @SuppressWarnings("unchecked")
        List<String> risks = (List<String>) resp.getData().get("riskFlags");
        assertThat(risks).noneMatch(flag -> flag.contains("过敏"));
    }
}
