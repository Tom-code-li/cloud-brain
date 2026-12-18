<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import EncounterTabs from '../components/EncounterTabs.vue';
import PageHeader from '../components/PageHeader.vue';
import PatientBanner from '../components/PatientBanner.vue';
import {
  extractVoiceToEmrAudio,
  extractVoiceToEmrJson,
  fetchOutpatientAiSuggestion,
  saveMedicalRecord
} from '../api/outpatient.js';
import { usePatientStore } from '../stores/patientStore.js';
import { clone } from '../utils/outpatientCore.js';
import { buildAiAssistantText, buildExamSuggestionText, pickDiagnosisDraft, requireAiSuccessData } from '../utils/aiAssistant.js';
import { createEmptyMedicalRecord } from '../mock/adapter.js';
import { medicalHomeDiagnosisLayout } from '../config/medicalHome.js';

const patientStore = usePatientStore();
const patient = computed(() => patientStore.state.activePatient);
const encounterContext = computed(() => patientStore.state.encounterContext);
const record = reactive(createEmptyMedicalRecord());
const aiDraft = ref('点击“生成初诊建议”后，这里会展示 AI 返回的完整诊断建议。');
const aiDiagnosisDraft = ref('');
const aiLoading = ref(false);
const saving = ref(false);

// Pre-visit AI Triage & Multimodal Context Card
const preTriageCollapsed = ref(false);

const parsedPreTriage = computed(() => {
  const raw = encounterContext.value?.preTriageSummary;
  if (!raw) return null;
  if (typeof raw === 'object') return raw;
  try {
    const obj = JSON.parse(raw);
    if (obj && typeof obj === 'object') return obj;
  } catch {
    // Plain text summary
  }
  return { summary: String(raw) };
});

const parsedMediaAnalysis = computed(() => {
  const raw = encounterContext.value?.uploadedMediaAnalysis;
  if (!raw) return null;
  if (typeof raw === 'object') return raw;
  try {
    return JSON.parse(raw);
  } catch {
    return { summary: String(raw) };
  }
});

const mediaMetricsRows = computed(() => {
  const media = parsedMediaAnalysis.value;
  if (!media) return [];
  if (Array.isArray(media)) return media;
  if (Array.isArray(media.abnormalIndicators)) return media.abnormalIndicators;
  if (Array.isArray(media.indicators)) return media.indicators;
  if (Array.isArray(media.items)) return media.items;
  return [];
});

const preTriageRiskFlags = computed(() => {
  const raw = encounterContext.value?.riskFlags;
  if (!raw) return [];
  if (Array.isArray(raw)) return raw;
  return String(raw)
    .split(/[;；,，\n]/)
    .map((s) => s.trim())
    .filter(Boolean);
});

const hasPreVisitContext = computed(
  () => Boolean(parsedPreTriage.value || parsedMediaAnalysis.value || preTriageRiskFlags.value.length)
);

function applyPreTriageToRecord(overwrite = false) {
  const pre = parsedPreTriage.value;
  if (!pre) {
    ElMessage.info('当前暂无可填入的诊前预问诊摘要');
    return;
  }
  const updates = {
    chiefComplaint: pre.chiefComplaint || pre.symptomSummary || pre.summary || '',
    presentIllness: pre.presentIllness || pre.symptomDetail || pre.summary || '',
    pastHistory: pre.pastHistory || '',
    allergyHistory: pre.allergyHistory || ''
  };
  let filledCount = 0;
  for (const [key, val] of Object.entries(updates)) {
    if (!val) continue;
    if (overwrite || !String(record[key] || '').trim()) {
      record[key] = val;
      filledCount += 1;
    }
  }
  if (filledCount === 0) {
    ElMessage.info('对应病历字段均已有内容，如需覆盖请点击“全量覆盖填入”');
  } else {
    ElMessage.success(overwrite ? `已全量覆盖填入 ${filledCount} 项预问诊信息` : `已向空白字段填入 ${filledCount} 项预问诊信息`);
  }
}

// Companion Voice-to-EMR Drawer (Option 2A: Web Speech + Audio Recording/Upload + Clinical Templates + Source Quote Highlight)
const emrDrawerVisible = ref(false);
const dialogueText = ref('');
const emrExtracting = ref(false);
const emrDegraded = ref(false);
const emrVoiceUrl = ref('');
const emrStructuredDraft = ref(null);
const activeQuoteField = ref('');
const activeSourceQuote = ref('');
const transcriptContainerRef = ref(null);

// Audio Recording (MediaRecorder) + Local File Upload
const isRecordingAudio = ref(false);
const recordedAudioFile = ref(null);
const recordedAudioName = ref('');
let mediaRecorder = null;
let recordedChunks = [];

// Live Browser Dictation (Web Speech API)
const isDictating = ref(false);
let speechRecognition = null;

const EMR_FIELD_META = [
  { key: 'chiefComplaint', label: '主诉', recordKey: 'chiefComplaint' },
  { key: 'presentIllness', label: '现病史', recordKey: 'presentIllness' },
  { key: 'pastHistory', label: '既往史', recordKey: 'pastHistory' },
  { key: 'allergyHistory', label: '过敏史', recordKey: 'allergyHistory' },
  { key: 'physicalExam', label: '体格检查', recordKey: 'physicalExam' },
  { key: 'preliminaryDiagnosis', label: '初步诊断', recordKey: 'diagnosisText' },
  { key: 'treatmentAdvice', label: '检查/治疗建议', recordKey: 'examSuggestion' }
];

const DEMO_DIALOGUE_TEMPLATES = [
  {
    key: 'respiratory',
    label: '呼吸内科：发热咳嗽',
    text: `医生：您好，请问今天哪里不舒服？
患者：医生您好，我反复咳嗽伴发热2天了，最高体温38.5度，咳少量黄痰，有点乏力。
医生：之前有吃过什么药吗？以前有什么慢性病或者药物过敏史吗？
患者：昨晚自己吃了一粒对乙酰氨基酚退烧，平时身体挺好没有高血压糖尿病，不过我对青霉素过敏。
医生：好的，我听一下肺部。双肺呼吸音偏粗，右下肺可闻及少许湿啰音，咽部轻度充血。
医生：目前考虑急性下呼吸道感染，社区获得性肺炎待排。先开血常规、C反应蛋白和胸部DR正位片进一步明确，注意避开青霉素类药物，多饮水休息。`
  },
  {
    key: 'cardiology',
    label: '心内科：胸闷高血压',
    text: `医生：您好，请问这次就诊主要是什么症状？
患者：最近3天反复胸闷伴心悸，走快了或者上楼梯更明显，休息几分钟能稍微缓解。
医生：既往有高血压、糖尿病或者心脏病史吗？对什么药物过敏？
患者：有高血压病史5年，平时断断续续吃降压药，对药物和食物都不过敏。
医生：查体血压152/94mmHg，心率92次/分，心律齐，双肺未闻及干湿啰音，双下肢无水肿。
医生：目前考虑胸闷待查，高血压病，冠心病待排。建议先做12导联心电图、心肌酶谱和血脂检查，低盐饮食并规律监测血压。`
  },
  {
    key: 'endocrine',
    label: '内分泌科：糖尿病复诊',
    text: `医生：您好，近期血糖控制得怎么样？有什么不适吗？
患者：最近2周觉得口渴多饮、夜尿增多，在家测空腹血糖都在9.5左右，偶尔有点头晕乏力。
医生：平时一直按时吃药吗？有没有过敏史？
患者：有2型糖尿病病史3年，一直在吃二甲双胍，没有药物过敏史。
医生：目前考虑2型糖尿病血糖控制不佳。先查空腹血糖、糖化血红蛋白、尿常规和肾功能，注意控制主食摄入并记录三餐前后血糖。`
  }
];

const highlightedTranscriptSegments = computed(() => {
  const text = dialogueText.value || '';
  const quote = (activeSourceQuote.value || '').trim();
  if (!text) return [];
  if (!quote) {
    return [{ text, highlight: false }];
  }
  const idx = text.indexOf(quote);
  if (idx < 0) {
    return [{ text, highlight: false }];
  }
  const segments = [];
  if (idx > 0) {
    segments.push({ text: text.slice(0, idx), highlight: false });
  }
  segments.push({ text: text.slice(idx, idx + quote.length), highlight: true });
  if (idx + quote.length < text.length) {
    segments.push({ text: text.slice(idx + quote.length), highlight: false });
  }
  return segments;
});

function openVoiceEmrDrawer() {
  emrDrawerVisible.value = true;
  // Hydrate previously persisted emr_ai_draft from encounter_context if available
  if (!emrStructuredDraft.value && encounterContext.value?.emrAiDraft) {
    try {
      const parsed = typeof encounterContext.value.emrAiDraft === 'string'
        ? JSON.parse(encounterContext.value.emrAiDraft)
        : encounterContext.value.emrAiDraft;
      if (parsed && typeof parsed === 'object' && parsed.chiefComplaint) {
        emrStructuredDraft.value = parsed;
      }
    } catch {
      // Ignore unparseable legacy draft
    }
  }
}

function loadDialogueTemplate(tpl) {
  dialogueText.value = tpl.text;
  activeQuoteField.value = '';
  activeSourceQuote.value = '';
  ElMessage.success(`已载入示例对话：${tpl.label}`);
}

function toggleLiveDictation() {
  if (isDictating.value) {
    stopLiveDictation();
    return;
  }
  const SpeechRec = typeof window !== 'undefined' && (window.SpeechRecognition || window.webkitSpeechRecognition);
  if (!SpeechRec) {
    ElMessage.warning('当前浏览器不支持原生实时语音识别，请使用音频录制上传或直接编辑对话文本');
    return;
  }
  try {
    speechRecognition = new SpeechRec();
    speechRecognition.lang = 'zh-CN';
    speechRecognition.continuous = true;
    speechRecognition.interimResults = false;
    speechRecognition.onresult = (event) => {
      for (let i = event.resultIndex; i < event.results.length; i += 1) {
        const transcript = event.results[i][0]?.transcript?.trim();
        if (transcript) {
          dialogueText.value = dialogueText.value
            ? `${dialogueText.value}\n患者：${transcript}`
            : `患者：${transcript}`;
        }
      }
    };
    speechRecognition.onerror = () => {
      isDictating.value = false;
    };
    speechRecognition.onend = () => {
      isDictating.value = false;
    };
    speechRecognition.start();
    isDictating.value = true;
    ElMessage.success('已开启实时语音转写，请开始对话');
  } catch (error) {
    isDictating.value = false;
    ElMessage.error(error?.message || '开启语音识别失败');
  }
}

function stopLiveDictation() {
  if (speechRecognition) {
    try {
      speechRecognition.stop();
    } catch {
      // ignore
    }
    speechRecognition = null;
  }
  isDictating.value = false;
}

async function toggleAudioRecording() {
  if (isRecordingAudio.value) {
    if (mediaRecorder && mediaRecorder.state !== 'inactive') {
      mediaRecorder.stop();
    }
    isRecordingAudio.value = false;
    return;
  }
  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
    ElMessage.warning('当前浏览器环境不支持麦克风录音，可直接上传本地音频文件或粘贴对话文本');
    return;
  }
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    recordedChunks = [];
    mediaRecorder = new MediaRecorder(stream);
    mediaRecorder.ondataavailable = (e) => {
      if (e.data && e.data.size > 0) {
        recordedChunks.push(e.data);
      }
    };
    mediaRecorder.onstop = () => {
      stream.getTracks().forEach((t) => t.stop());
      const blob = new Blob(recordedChunks, { type: 'audio/webm' });
      const file = new File([blob], `consult-${Date.now()}.webm`, { type: 'audio/webm' });
      recordedAudioFile.value = file;
      recordedAudioName.value = file.name;
      ElMessage.success('录音已完成，点击“上传音频生成病历”即可转写抽取');
    };
    mediaRecorder.start();
    isRecordingAudio.value = true;
    ElMessage.info('正在录音，再次点击按钮结束录音');
  } catch (error) {
    isRecordingAudio.value = false;
    ElMessage.error(error?.message || '无法访问麦克风，请检查浏览器权限');
  }
}

function handleAudioFileSelect(event) {
  const file = event?.target?.files?.[0];
  if (!file) return;
  recordedAudioFile.value = file;
  recordedAudioName.value = file.name;
  ElMessage.success(`已选择音频文件：${file.name}`);
}

async function runVoiceToEmr({ useAudio = false } = {}) {
  if (!patient.value) {
    ElMessage.warning('请先选择患者');
    return;
  }
  if (useAudio && !recordedAudioFile.value) {
    ElMessage.warning('请先录制或选择一个音频文件');
    return;
  }
  if (!useAudio && !dialogueText.value.trim()) {
    ElMessage.warning('请先输入医患对话文本，或载入示例模板');
    return;
  }

  emrExtracting.value = true;
  try {
    let res;
    if (useAudio) {
      const formData = new FormData();
      formData.append('audio', recordedAudioFile.value);
      if (dialogueText.value.trim()) {
        formData.append('dialogue', dialogueText.value.trim());
      }
      if (patientStore.state.registration?.registrationId) {
        formData.append('registrationId', String(patientStore.state.registration.registrationId));
      }
      if (record.visitId || patientStore.state.visit?.visitId) {
        formData.append('visitId', String(record.visitId || patientStore.state.visit.visitId));
      }
      if (resolveNumericPatientId()) {
        formData.append('patientId', String(resolveNumericPatientId()));
      }
      if (patient.value?.name) {
        formData.append('patientName', patient.value.name);
      }
      res = await extractVoiceToEmrAudio(formData);
    } else {
      res = await extractVoiceToEmrJson({
        registrationId: patientStore.state.registration?.registrationId || null,
        visitId: record.visitId || patientStore.state.visit?.visitId || null,
        patientId: resolveNumericPatientId(),
        patientName: patient.value?.name || '',
        dialogue: dialogueText.value.trim()
      });
    }

    const data = res?.data?.data || {};
    emrDegraded.value = Boolean(data.degraded);
    emrVoiceUrl.value = data.voiceTranscriptUrl || '';
    if (data.dialogue) {
      dialogueText.value = data.dialogue;
    }
    emrStructuredDraft.value = data.draft || null;
    activeQuoteField.value = '';
    activeSourceQuote.value = '';
    ElMessage.success(
      emrDegraded.value
        ? '已通过本地规则降级引擎抽取结构化病历草稿（请重点复核标黄低置信度字段）'
        : 'AI 结构化病历草稿生成成功'
    );
  } catch (error) {
    ElMessage.error(error?.message || '语音/对话生成结构化病历失败');
  } finally {
    emrExtracting.value = false;
  }
}

async function focusFieldQuote(fieldKey) {
  const field = emrStructuredDraft.value?.[fieldKey];
  activeQuoteField.value = fieldKey;
  activeSourceQuote.value = field?.sourceQuote || '';
  if (!activeSourceQuote.value) {
    ElMessage.info('该字段暂无对应原文片段，请医生结合对话人工核对');
    return;
  }
  await nextTick();
  const markEl = transcriptContainerRef.value?.querySelector('mark.emr-quote-mark');
  if (markEl && typeof markEl.scrollIntoView === 'function') {
    markEl.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }
}

function confidenceTagType(confidence) {
  if (confidence === 'HIGH') return 'success';
  if (confidence === 'MEDIUM') return 'primary';
  return 'warning';
}

function confidenceLabel(confidence) {
  if (confidence === 'HIGH') return '高置信度';
  if (confidence === 'MEDIUM') return '中置信度';
  return '低置信度·请复核';
}

function applyEmrDraftToForm(overwrite = false) {
  if (!emrStructuredDraft.value) {
    ElMessage.warning('请先生成结构化病历草稿');
    return;
  }
  let filled = 0;
  for (const meta of EMR_FIELD_META) {
    const val = emrStructuredDraft.value?.[meta.key]?.value?.trim();
    if (!val) continue;
    if (overwrite || !String(record[meta.recordKey] || '').trim()) {
      record[meta.recordKey] = val;
      filled += 1;
    }
  }
  if (filled === 0) {
    ElMessage.info('目标病历字段均已有内容，如需替换请点击“全量覆盖填入病历”');
  } else {
    ElMessage.success(overwrite ? `已全量覆盖填入 ${filled} 项病历字段` : `已向空白字段填入 ${filled} 项病历字段`);
    emrDrawerVisible.value = false;
  }
}

function resolveNumericPatientId() {
  const raw = record.patientId ?? patient.value?.patientId;
  const num = Number(raw);
  return Number.isFinite(num) && num > 0 ? num : raw;
}

watch(
  () => patientStore.state.medicalRecord,
  (value) => {
    Object.assign(record, createEmptyMedicalRecord(), clone(value || createEmptyMedicalRecord()));
    aiDraft.value = value?.diagnosisText || '点击“生成初诊建议”后，这里会展示 AI 返回的完整诊断建议。';
    aiDiagnosisDraft.value = value?.diagnosisText || '';
  },
  { immediate: true }
);

onMounted(async () => {
  try {
    await patientStore.ensurePatientHydrated();
  } catch (error) {
    ElMessage.error(error?.message || '加载患者病历上下文失败');
  }
});

onBeforeUnmount(() => {
  stopLiveDictation();
  if (mediaRecorder && mediaRecorder.state !== 'inactive') {
    mediaRecorder.stop();
  }
});

function useAiDraft() {
  record.diagnosisText = pickDiagnosisDraft({ diagnosisDraft: aiDiagnosisDraft.value }, record.diagnosisText);
  ElMessage.success('已填入 AI 建议');
}

async function generateInitialSuggestion() {
  if (!patient.value) {
    ElMessage.warning('请先选择患者');
    return;
  }
  aiLoading.value = true;
  try {
    const res = await fetchOutpatientAiSuggestion({
      sceneCode: 'OUTPATIENT_INITIAL_SUGGESTION',
      patientId: resolveNumericPatientId(),
      visitId: record.visitId || patientStore.state.visit?.visitId,
      recordId: record.recordId,
      currentChiefComplaint: record.chiefComplaint,
      currentPresentIllness: record.presentIllness,
      currentPhysicalExam: record.physicalExam,
      currentDiagnosis: record.diagnosisText,
      allergyHistory: record.allergyHistory,
      pastHistory: record.pastHistory
    });
    const suggestion = requireAiSuccessData(res);
    aiDiagnosisDraft.value = suggestion.diagnosisDraft || '';
    aiDraft.value = buildAiAssistantText(suggestion) || aiDraft.value;
    const examSuggestionText = buildExamSuggestionText(suggestion);
    if (examSuggestionText) {
      record.examSuggestion = examSuggestionText;
    }
    if (suggestion.diagnosisDraft) {
      record.diagnosisText = suggestion.diagnosisDraft;
    }
    ElMessage.success('已生成初诊建议');
  } catch (error) {
    ElMessage.error(error?.message || 'AI 初诊建议生成失败');
  } finally {
    aiLoading.value = false;
  }
}

function resetForm() {
  const currentRecord = patientStore.state.medicalRecord || {};
  Object.assign(record, createEmptyMedicalRecord(), {
    patientId: currentRecord.patientId || patient.value?.patientId || null,
    visitId: currentRecord.visitId || patientStore.state.visit?.visitId || null,
    recordId: currentRecord.recordId || null,
    status: currentRecord.status || '初诊暂存',
    finalDiagnosis: currentRecord.finalDiagnosis || '',
    finalOpinion: currentRecord.finalOpinion || ''
  });
  aiDraft.value = '点击“生成初诊建议”后，这里会展示 AI 返回的完整诊断建议。';
}

async function saveRecord() {
  if (!patient.value) {
    ElMessage.warning('请先选择患者');
    return;
  }
  saving.value = true;
  try {
    const res = await saveMedicalRecord({
      recordId: record.recordId || null,
      patientId: resolveNumericPatientId(),
      visitId: record.visitId || patientStore.state.visit?.visitId,
      chiefComplaint: record.chiefComplaint,
      presentIllness: record.presentIllness,
      currentTreatment: record.currentTreatment,
      pastHistory: record.pastHistory,
      allergyHistory: record.allergyHistory,
      physicalExam: record.physicalExam,
      auxiliaryExam: record.auxiliaryExam || '',
      diagnosis: record.diagnosisText,
      treatmentAdvice: record.examSuggestion,
      doctorNote: record.notes,
      status: record.status || '初诊暂存'
    });
    const returnedRecordId = res?.data?.data?.recordId;
    if (returnedRecordId) {
      record.recordId = returnedRecordId;
    }
    record.patientId = resolveNumericPatientId();
    record.visitId = record.visitId || patientStore.state.visit?.visitId || null;
    patientStore.setMedicalRecord(record);
    ElMessage.success('病历首页已保存');
  } catch (error) {
    ElMessage.error(error?.message || '保存病历首页失败');
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <section v-if="patient">
    <PatientBanner :patient="patient" />
    <EncounterTabs />
    <PageHeader title="病历首页" description="支持诊前 AI 预问诊上下文接力、伴随式语音/对话病历抽取与原文溯源高亮。">
      <el-space :size="8">
        <el-button size="small" type="primary" plain @click="openVoiceEmrDrawer">伴随式语音/对话病历</el-button>
        <el-tag effect="light" type="primary">门诊医生工作站</el-tag>
      </el-space>
    </PageHeader>

    <el-card v-if="hasPreVisitContext" class="panel pre-triage-card">
      <template #header>
        <div class="pre-triage-header">
          <div class="pre-triage-title">
            <span>诊前 AI 预问诊 &amp; 多模态上下文接力</span>
            <el-tag
              v-for="flag in preTriageRiskFlags"
              :key="flag"
              size="small"
              type="danger"
              effect="light"
            >
              {{ flag }}
            </el-tag>
          </div>
          <el-space :size="8">
            <el-button size="small" type="primary" plain @click="applyPreTriageToRecord(false)">仅填充空白字段</el-button>
            <el-button size="small" type="warning" plain @click="applyPreTriageToRecord(true)">全量覆盖填入</el-button>
            <el-button size="small" link @click="preTriageCollapsed = !preTriageCollapsed">
              {{ preTriageCollapsed ? '展开' : '收起' }}
            </el-button>
          </el-space>
        </div>
      </template>

      <div v-show="!preTriageCollapsed" class="pre-triage-body">
        <div v-if="parsedPreTriage" class="pre-triage-summary">
          <div v-if="parsedPreTriage.chiefComplaint"><strong>预问诊主诉：</strong>{{ parsedPreTriage.chiefComplaint }}</div>
          <div v-if="parsedPreTriage.presentIllness"><strong>症状经过：</strong>{{ parsedPreTriage.presentIllness }}</div>
          <div v-if="parsedPreTriage.allergyHistory"><strong>自报过敏史：</strong>{{ parsedPreTriage.allergyHistory }}</div>
          <div v-if="parsedPreTriage.summary && !parsedPreTriage.chiefComplaint"><strong>预问诊摘要：</strong>{{ parsedPreTriage.summary }}</div>
        </div>

        <div v-if="parsedMediaAnalysis" class="pre-triage-media">
          <div class="pre-triage-subhead">多模态化验单 / 药盒识别结果</div>
          <el-table v-if="mediaMetricsRows.length" :data="mediaMetricsRows" size="small" border stripe>
            <el-table-column prop="name" label="指标/药品" min-width="140" />
            <el-table-column prop="value" label="识别结果" min-width="120" />
            <el-table-column prop="referenceRange" label="参考范围" min-width="120" />
            <el-table-column prop="status" label="提示" width="100" />
          </el-table>
          <div v-else class="pre-triage-media-text">
            {{ parsedMediaAnalysis.summary || JSON.stringify(parsedMediaAnalysis) }}
          </div>
        </div>
      </div>
    </el-card>

    <div class="medical-home-grid">
      <el-card class="panel medical-card medical-editor-card">
        <div class="medical-form">
          <div class="medical-row">
            <div class="medical-label">主诉</div>
            <div class="medical-field"><el-input v-model="record.chiefComplaint" type="textarea" :rows="2" placeholder="请输入主诉" /></div>
          </div>
          <div class="medical-row">
            <div class="medical-label">现病史</div>
            <div class="medical-field"><el-input v-model="record.presentIllness" type="textarea" :rows="2" placeholder="请输入现病史" /></div>
          </div>
          <div class="medical-row">
            <div class="medical-label">现病治疗情况</div>
            <div class="medical-field"><el-input v-model="record.currentTreatment" type="textarea" :rows="2" placeholder="请输入现病治疗情况" /></div>
          </div>
          <div class="medical-row">
            <div class="medical-label">既往史</div>
            <div class="medical-field"><el-input v-model="record.pastHistory" type="textarea" :rows="2" placeholder="请输入既往史" /></div>
          </div>
          <div class="medical-row">
            <div class="medical-label">过敏史</div>
            <div class="medical-field"><el-input v-model="record.allergyHistory" type="textarea" :rows="2" placeholder="请输入过敏史" /></div>
          </div>
          <div class="medical-row">
            <div class="medical-label">体格检查</div>
            <div class="medical-field"><el-input v-model="record.physicalExam" type="textarea" :rows="2" placeholder="请输入体格检查信息" /></div>
          </div>
          <div class="medical-row diagnosis-wide-row">
            <div class="medical-label">诊断</div>
            <div class="medical-field diagnosis-editor">
              <el-input
                v-model="record.diagnosisText"
                type="textarea"
                :rows="medicalHomeDiagnosisLayout.editor.rows"
                :placeholder="medicalHomeDiagnosisLayout.editor.placeholder"
              />
            </div>
          </div>
          <div class="medical-row">
            <div class="medical-label">检查检验建议</div>
            <div class="medical-field"><el-input v-model="record.examSuggestion" type="textarea" :rows="2" placeholder="请输入检查/检验建议" /></div>
          </div>
          <div class="medical-row">
            <div class="medical-label">注意事项</div>
            <div class="medical-field"><el-input v-model="record.notes" type="textarea" :rows="2" placeholder="请输入注意事项" /></div>
          </div>
        </div>

        <div class="bottom-actions">
          <el-button type="primary" :loading="saving" @click="saveRecord">保存</el-button>
          <el-button @click="resetForm">清空</el-button>
        </div>
      </el-card>

      <el-card class="panel ai-assistant-card">
        <template #header>{{ medicalHomeDiagnosisLayout.assistant.title }}</template>
        <div class="ai-assistant">
          <div class="medical-home-ai-hero">
            <div class="medical-home-ai-title">AI 诊断提示</div>
            <div class="medical-home-ai-subtitle">基于主诉、现病史、体格检查和过敏信息生成诊断建议，并同步检查/检验建议。</div>
          </div>
          <div class="medical-home-ai-chip-row">
            <span v-for="tip in medicalHomeDiagnosisLayout.assistant.tips" :key="tip" class="medical-home-ai-chip">{{ tip }}</span>
          </div>
          <div class="medical-home-ai-editor-shell">
            <div class="medical-home-ai-editor-label">AI 完整建议</div>
            <el-input v-model="aiDraft" class="medical-home-ai-editor" type="textarea" :rows="16" />
          </div>
          <div class="bottom-actions compact-actions medical-home-ai-actions">
            <el-button :loading="aiLoading" @click="generateInitialSuggestion">生成初诊建议</el-button>
            <el-button type="primary" plain @click="useAiDraft">填入诊断</el-button>
            <el-button type="success" plain @click="openVoiceEmrDrawer">语音病历抽取</el-button>
          </div>
        </div>
      </el-card>
    </div>

    <el-drawer
      v-model="emrDrawerVisible"
      title="伴随式语音 / 对话生成结构化病历（原文溯源高亮）"
      size="78%"
      destroy-on-close
    >
      <div class="emr-drawer-toolbar">
        <el-space wrap :size="8">
          <el-button
            size="small"
            :type="isDictating ? 'danger' : 'primary'"
            plain
            @click="toggleLiveDictation"
          >
            {{ isDictating ? '停止实时语音识别' : '实时语音转文字' }}
          </el-button>
          <el-button
            size="small"
            :type="isRecordingAudio ? 'danger' : 'success'"
            plain
            @click="toggleAudioRecording"
          >
            {{ isRecordingAudio ? '结束音频录制' : '录制问诊音频' }}
          </el-button>
          <label class="emr-file-upload-btn">
            选择音频文件
            <input type="file" accept="audio/*" hidden @change="handleAudioFileSelect" />
          </label>
          <el-button
            v-if="recordedAudioFile"
            size="small"
            type="success"
            :loading="emrExtracting"
            @click="runVoiceToEmr({ useAudio: true })"
          >
            上传音频生成病历（{{ recordedAudioName }}）
          </el-button>
          <el-button
            size="small"
            type="primary"
            :loading="emrExtracting"
            @click="runVoiceToEmr({ useAudio: false })"
          >
            从对话抽取结构化病历
          </el-button>
        </el-space>
        <div class="emr-template-bar">
          <span class="emr-template-label">快速演示模板：</span>
          <el-button
            v-for="tpl in DEMO_DIALOGUE_TEMPLATES"
            :key="tpl.key"
            size="small"
            link
            type="primary"
            @click="loadDialogueTemplate(tpl)"
          >
            {{ tpl.label }}
          </el-button>
        </div>
      </div>

      <el-alert
        v-if="emrDegraded"
        type="warning"
        show-icon
        :closable="false"
        class="emr-alert"
        title="当前处于无 API Key 本地规则降级模式（degraded: true），已基于输入对话真实抽取字段与原文溯源，请医生核对低置信度项。"
      />

      <div class="emr-drawer-grid">
        <div class="emr-draft-pane">
          <div class="emr-pane-title">
            <span>结构化病历草稿（点击字段卡片 → 右侧高亮定位原句）</span>
            <el-space v-if="emrStructuredDraft" :size="6">
              <el-button size="small" type="primary" plain @click="applyEmrDraftToForm(false)">仅填充空白字段</el-button>
              <el-button size="small" type="warning" plain @click="applyEmrDraftToForm(true)">全量覆盖填入病历</el-button>
            </el-space>
          </div>

          <el-empty v-if="!emrStructuredDraft" description="请先录音、语音输入或载入医患对话后点击抽取" />

          <div v-else class="emr-field-list">
            <div
              v-for="meta in EMR_FIELD_META"
              :key="meta.key"
              class="emr-field-card"
              :class="{
                'is-low-confidence': emrStructuredDraft[meta.key]?.confidence === 'LOW',
                'is-active': activeQuoteField === meta.key
              }"
              @click="focusFieldQuote(meta.key)"
            >
              <div class="emr-field-card-head">
                <span class="emr-field-name">{{ meta.label }}</span>
                <el-tag size="small" :type="confidenceTagType(emrStructuredDraft[meta.key]?.confidence)">
                  {{ confidenceLabel(emrStructuredDraft[meta.key]?.confidence) }}
                </el-tag>
              </div>
              <el-input
                v-model="emrStructuredDraft[meta.key].value"
                type="textarea"
                :rows="2"
                size="small"
                @click.stop
              />
              <div v-if="emrStructuredDraft[meta.key]?.sourceQuote" class="emr-field-quote">
                溯源原句：{{ emrStructuredDraft[meta.key].sourceQuote }}
              </div>
            </div>
          </div>
        </div>

        <div class="emr-dialogue-pane">
          <div class="emr-pane-title">
            <span>医患问诊对话原文</span>
            <span v-if="emrVoiceUrl" class="emr-audio-url">音频存证：{{ emrVoiceUrl }}</span>
          </div>

          <div ref="transcriptContainerRef" class="emr-transcript-highlight-box">
            <template v-if="highlightedTranscriptSegments.length">
              <template v-for="(seg, idx) in highlightedTranscriptSegments" :key="idx">
                <mark v-if="seg.highlight" class="emr-quote-mark">{{ seg.text }}</mark>
                <span v-else>{{ seg.text }}</span>
              </template>
            </template>
            <span v-else class="emr-transcript-placeholder">对话原文将在此展示；点击左侧任意病历字段将高亮定位对应原句。</span>
          </div>

          <div class="emr-dialogue-editor-label">编辑 / 补充对话文本</div>
          <el-input
            v-model="dialogueText"
            type="textarea"
            :rows="10"
            placeholder="请输入或通过上方实时语音/模板导入医患问诊对话（支持“医生：...”“患者：...”分段）"
          />
        </div>
      </div>
    </el-drawer>
  </section>

  <div v-else class="empty-box">
    <el-empty description="请先在患者查看中选择一个患者" />
  </div>
</template>

<style scoped>
.pre-triage-card {
  margin-bottom: 10px;
  border-left: 3px solid var(--his-blue);
}
.pre-triage-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.pre-triage-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 600;
  color: #1e3a5f;
}
.pre-triage-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
  font-size: 13px;
  line-height: 1.6;
}
.pre-triage-subhead {
  font-weight: 600;
  margin-bottom: 6px;
  color: #334155;
}
.emr-drawer-toolbar {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 12px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--his-border);
}
.emr-file-upload-btn {
  display: inline-flex;
  align-items: center;
  padding: 5px 11px;
  font-size: 12px;
  border: 1px solid #dcdfe6;
  border-radius: 4px;
  cursor: pointer;
  color: #606266;
  background: #fff;
}
.emr-file-upload-btn:hover {
  border-color: var(--his-blue);
  color: var(--his-blue);
}
.emr-template-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 12px;
}
.emr-template-label {
  color: #64748b;
}
.emr-alert {
  margin-bottom: 12px;
}
.emr-drawer-grid {
  display: grid;
  grid-template-columns: 1.15fr 1fr;
  gap: 14px;
}
.emr-pane-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 10px;
  color: #334155;
}
.emr-field-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 66vh;
  overflow-y: auto;
  padding-right: 4px;
}
.emr-field-card {
  border: 1px solid var(--his-border);
  border-radius: 6px;
  padding: 8px 10px;
  background: #fff;
  cursor: pointer;
  transition: border-color 0.15s, background-color 0.15s;
}
.emr-field-card.is-low-confidence {
  background: #fffbeb;
  border-color: #f59e0b;
}
.emr-field-card.is-active {
  border-color: var(--his-blue);
  box-shadow: 0 0 0 2px rgba(39, 155, 255, 0.18);
}
.emr-field-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}
.emr-field-name {
  font-weight: 600;
  font-size: 13px;
  color: #1e293b;
}
.emr-field-quote {
  margin-top: 6px;
  font-size: 12px;
  color: #475569;
  background: #f8fafc;
  padding: 4px 8px;
  border-radius: 4px;
}
.emr-transcript-highlight-box {
  white-space: pre-wrap;
  line-height: 1.75;
  font-size: 13px;
  background: #f8fbff;
  border: 1px solid var(--his-border);
  border-radius: 6px;
  padding: 10px 12px;
  min-height: 200px;
  max-height: 36vh;
  overflow-y: auto;
  margin-bottom: 12px;
}
.emr-quote-mark {
  background: #fef08a;
  color: #713f12;
  padding: 1px 3px;
  border-radius: 3px;
  font-weight: 600;
}
.emr-transcript-placeholder {
  color: #94a3b8;
}
.emr-dialogue-editor-label {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
  margin-bottom: 6px;
}
.emr-audio-url {
  font-size: 11px;
  color: #64748b;
  font-weight: 400;
}
</style>
