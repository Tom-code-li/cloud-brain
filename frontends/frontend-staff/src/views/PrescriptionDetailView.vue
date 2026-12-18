<script setup>
import { computed, onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import EncounterTabs from '../components/EncounterTabs.vue';
import LibraryDialog from '../components/LibraryDialog.vue';
import {
  auditPrescription as auditPrescriptionApi,
  fetchDrugs,
  fetchPrescriptions,
  submitPrescription as submitPrescriptionApi
} from '../api/outpatient.js';
import { usePatientStore } from '../stores/patientStore.js';
import { appendUniqueByCode } from '../utils/outpatientCore.js';

const patientStore = usePatientStore();
const patient = computed(() => patientStore.state.activePatient);
const medicalRecord = computed(() => patientStore.state.medicalRecord);
const drugs = ref([]);
const selectedDrugCodes = ref([]);
const dialogVisible = ref(false);
const keyword = ref('');
const libraryItems = ref([]);
const submitting = ref(false);

// Smart Prescription Audit State (Option 3A)
const auditing = ref(false);
const auditResult = ref(null);
const overrideDialogVisible = ref(false);
const overrideReason = ref('');

// Submitted prescriptions for current visit (GET /api/prescriptions?visitId=)
const submittedPrescriptions = ref([]);
const loadingPrescriptions = ref(false);

const DIMENSION_LABELS = {
  ALLERGY: '过敏冲突',
  DDI: '药物相互作用',
  DUPLICATE: '重复用药',
  DOSAGE: '剂量/人群禁忌',
  STOCK: '药房实时库存'
};

const total = computed(() =>
  Number(
    drugs.value
      .reduce((sum, item) => sum + Number(item.price || 0) * Number(item.count || 1), 0)
      .toFixed(2)
  )
);

const isAuditBlocked = computed(
  () => Boolean(auditResult.value && (auditResult.value.blocked || auditResult.value.riskLevel === 'BLOCK'))
);

const allSelected = computed({
  get() {
    return drugs.value.length > 0 && selectedDrugCodes.value.length === drugs.value.length;
  },
  set(checked) {
    selectedDrugCodes.value = checked ? drugs.value.map((item) => item.code) : [];
  }
});

onMounted(async () => {
  try {
    await patientStore.ensurePatientHydrated();
    await loadSubmittedPrescriptions();
  } catch (error) {
    ElMessage.error(error?.message || '恢复患者处方上下文失败');
  }
});

async function loadSubmittedPrescriptions() {
  const visitId = medicalRecord.value?.visitId || patientStore.state.visit?.visitId;
  if (!visitId) {
    submittedPrescriptions.value = [];
    return;
  }
  loadingPrescriptions.value = true;
  try {
    const res = await fetchPrescriptions({ visitId });
    submittedPrescriptions.value = res.data.list || [];
  } catch (error) {
    ElMessage.error(error?.message || '加载本诊已开处方失败');
  } finally {
    loadingPrescriptions.value = false;
  }
}

async function loadDrugLibrary() {
  try {
    const res = await fetchDrugs(keyword.value);
    libraryItems.value = res.data.list;
  } catch (error) {
    ElMessage.error(error?.message || '加载药品目录失败');
  }
}

async function openDialog() {
  dialogVisible.value = true;
  await loadDrugLibrary();
}

function addDrug(row) {
  const next = appendUniqueByCode(drugs.value, {
    ...row,
    dosage: '',
    frequency: '',
    usageMethod: '',
    days: 1,
    count: 1
  });
  if (next.length === drugs.value.length) {
    ElMessage.warning('该药品已存在');
    return;
  }
  drugs.value = next;
  auditResult.value = null;
}

function removeDrug(index) {
  const removed = drugs.value[index];
  drugs.value.splice(index, 1);
  if (removed?.code) {
    selectedDrugCodes.value = selectedDrugCodes.value.filter((code) => code !== removed.code);
  }
  auditResult.value = null;
}

function removeSelectedDrugs() {
  if (!selectedDrugCodes.value.length) {
    return;
  }
  const selectedSet = new Set(selectedDrugCodes.value);
  drugs.value = drugs.value.filter((item) => !selectedSet.has(item.code));
  selectedDrugCodes.value = [];
  auditResult.value = null;
}

function clearDrugs() {
  drugs.value = [];
  selectedDrugCodes.value = [];
  auditResult.value = null;
  overrideReason.value = '';
}

function buildAuditRequestPayload() {
  return {
    patientId: medicalRecord.value?.patientId || patient.value?.patientId,
    visitId: medicalRecord.value?.visitId || patientStore.state.visit?.visitId,
    diagnosis: medicalRecord.value?.finalDiagnosis || medicalRecord.value?.diagnosisText || '',
    allergyHistory: medicalRecord.value?.allergyHistory || '',
    pastHistory: medicalRecord.value?.pastHistory || '',
    items: drugs.value.map((item) => ({
      drugId: item.drugId || item.id,
      drugCode: item.code,
      drugName: item.name,
      dosage: item.dosage,
      frequency: item.frequency,
      days: Number(item.days || 1),
      quantity: Number(item.count || 1)
    }))
  };
}

async function runPrescriptionAudit({ silentPassToast = false } = {}) {
  if (!patient.value || !medicalRecord.value?.visitId) {
    ElMessage.warning('请先选择患者');
    return null;
  }
  if (!drugs.value.length) {
    ElMessage.warning('请先添加药品');
    return null;
  }
  auditing.value = true;
  try {
    const res = await auditPrescriptionApi(buildAuditRequestPayload());
    const data = res?.data?.data || null;
    auditResult.value = data;
    if (data) {
      if (data.blocked || data.riskLevel === 'BLOCK') {
        ElMessage.error('智慧审方检测到高危冲突（BLOCK），已禁止提交，请更换药品');
      } else if (data.riskLevel === 'WARN') {
        ElMessage.warning('智慧审方检测到警示级风险（WARN），提交需填写临床强制放行理由');
      } else if (!silentPassToast) {
        ElMessage.success('智慧审方通过（PASS）');
      }
    }
    return data;
  } catch (error) {
    ElMessage.error(error?.message || '调用智慧审方服务失败');
    return null;
  } finally {
    auditing.value = false;
  }
}

async function performSubmitPrescription(clinicalOverrideReason = '') {
  submitting.value = true;
  try {
    await submitPrescriptionApi({
      patientId: medicalRecord.value.patientId,
      visitId: medicalRecord.value.visitId,
      recordId: medicalRecord.value.recordId,
      diagnosis: medicalRecord.value.finalDiagnosis || medicalRecord.value.diagnosisText,
      usageNote: '门诊处方',
      overrideReason: clinicalOverrideReason || undefined,
      auditNote: clinicalOverrideReason || auditResult.value?.summary || undefined,
      items: drugs.value.map((item) => ({
        drugId: item.drugId || item.id,
        code: item.code,
        name: item.name,
        spec: item.spec,
        price: item.price,
        quantity: item.count,
        dosage: item.dosage,
        frequency: item.frequency,
        usageMethod: item.usageMethod,
        days: item.days
      }))
    });
    overrideDialogVisible.value = false;
    overrideReason.value = '';
    await patientStore.refreshSelectedPatient({ preserveAi: true, preserveReports: true });
    clearDrugs();
    await loadSubmittedPrescriptions();
    ElMessage.success('处方已开立');
  } catch (error) {
    ElMessage.error(error?.message || '开立处方失败');
  } finally {
    submitting.value = false;
  }
}

async function submitPrescription() {
  if (!patient.value || !medicalRecord.value?.visitId) {
    ElMessage.warning('请先选择患者');
    return;
  }
  if (!drugs.value.length) {
    ElMessage.warning('请先添加药品');
    return;
  }
  const latestAudit = await runPrescriptionAudit({ silentPassToast: true });
  if (!latestAudit) {
    // Allow backend hard validation to handle fallback when service-ai is offline
    await performSubmitPrescription();
    return;
  }
  if (latestAudit.blocked || latestAudit.riskLevel === 'BLOCK') {
    return;
  }
  if (latestAudit.riskLevel === 'WARN') {
    overrideDialogVisible.value = true;
    return;
  }
  await performSubmitPrescription();
}

async function confirmWarnOverrideSubmit() {
  const reason = overrideReason.value.trim();
  if (!reason) {
    ElMessage.warning('请填写临床强制放行理由（不可为空）');
    return;
  }
  await performSubmitPrescription(reason);
}

function severityTagType(severity) {
  if (severity === 'BLOCK') return 'danger';
  if (severity === 'WARN') return 'warning';
  return 'info';
}

function riskBannerType(riskLevel) {
  if (riskLevel === 'BLOCK') return 'error';
  if (riskLevel === 'WARN') return 'warning';
  return 'success';
}

function formatPrescriptionItems(items = []) {
  return items
    .map((i) => `${i.drugName} × ${i.quantity}${i.dosage ? `（${i.dosage}）` : ''}`)
    .join('；');
}
</script>

<template>
  <section v-if="patient">
    <div class="patient-banner">
      <span class="label">患者信息：</span>
      <span class="chip">姓名：{{ patient.name }}</span>
      <span class="chip">病历号：{{ patient.id }}</span>
      <span class="chip">年龄：{{ patient.age }}</span>
      <span class="chip">性别：{{ patient.gender }}</span>
    </div>
    <EncounterTabs />

    <h2 class="legacy-title">开设处方</h2>
    <div class="legacy-layout">
      <div class="legacy-prescription-head">
        <div class="amount-tag">处方金额：{{ total.toFixed(2) }} 元</div>
        <div class="diagnosis-hint">
          当前诊断：{{ medicalRecord?.finalDiagnosis || medicalRecord?.diagnosisText || '未填写' }}
          <span v-if="medicalRecord?.allergyHistory"> ｜ 过敏史：{{ medicalRecord.allergyHistory }}</span>
        </div>
      </div>

      <div class="legacy-toolbar">
        <button class="legacy-link-btn" :disabled="selectedDrugCodes.length === 0" @click="removeSelectedDrugs">删除</button>
        <button class="legacy-link-btn primary" @click="openDialog">新增</button>
        <el-button size="small" type="warning" plain :loading="auditing" :disabled="!drugs.length" @click="runPrescriptionAudit()">
          AI 智慧预审
        </el-button>
      </div>

      <table class="legacy-table">
        <thead>
          <tr>
            <th><input v-model="allSelected" type="checkbox" /></th>
            <th>药品名称</th>
            <th>药品规格</th>
            <th>单价</th>
            <th>剂量</th>
            <th>频次</th>
            <th>用法</th>
            <th>天数</th>
            <th>数量</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, index) in drugs" :key="row.code">
            <td><input v-model="selectedDrugCodes" :value="row.code" type="checkbox" /></td>
            <td>{{ row.name }}</td>
            <td>{{ row.spec }}</td>
            <td>{{ Number(row.price).toFixed(2) }}</td>
            <td><el-input v-model="row.dosage" size="small" placeholder="剂量" /></td>
            <td><el-input v-model="row.frequency" size="small" placeholder="频次" /></td>
            <td><el-input v-model="row.usageMethod" size="small" placeholder="用法" /></td>
            <td><el-input-number v-model="row.days" :min="1" size="small" /></td>
            <td><el-input-number v-model="row.count" :min="1" size="small" /></td>
            <td><button class="legacy-link-btn danger" @click="removeDrug(index)">删除</button></td>
          </tr>
        </tbody>
      </table>

      <div v-if="auditResult" class="audit-result-panel">
        <el-alert
          :type="riskBannerType(auditResult.riskLevel)"
          show-icon
          :closable="false"
          :title="`智慧处方五维审方结论：${auditResult.riskLevel} — ${auditResult.summary || ''}`"
        />

        <div v-if="auditResult.issues?.length" class="audit-issues-list">
          <div
            v-for="(issue, idx) in auditResult.issues"
            :key="idx"
            class="audit-issue-item"
            :class="`severity-${(issue.severity || 'INFO').toLowerCase()}`"
          >
            <div class="audit-issue-head">
              <el-tag size="small" :type="severityTagType(issue.severity)">{{ issue.severity }}</el-tag>
              <el-tag size="small" effect="plain">{{ DIMENSION_LABELS[issue.dimension] || issue.dimension }}</el-tag>
              <strong v-if="issue.drugName">{{ issue.drugName }}</strong>
            </div>
            <div class="audit-issue-detail">{{ issue.detail }}</div>
            <div v-if="issue.suggestion" class="audit-issue-suggestion">替代/处理建议：{{ issue.suggestion }}</div>
          </div>
        </div>

        <div v-if="auditResult.citations?.length" class="audit-citations-box">
          <div class="audit-citations-title">RAG 临床指南 / 药品说明书条款依据</div>
          <div v-for="(cite, idx) in auditResult.citations" :key="idx" class="audit-citation-item">
            <strong>《{{ cite.docName }}》</strong>
            <span v-if="cite.section"> · {{ cite.section }}</span>
            <div class="audit-citation-snippet">{{ cite.snippet }}</div>
          </div>
        </div>
      </div>

      <div class="bottom-actions">
        <el-button
          type="primary"
          :loading="submitting || auditing"
          :disabled="isAuditBlocked"
          @click="submitPrescription"
        >
          {{ isAuditBlocked ? '存在高危拦截，禁止开立' : '开立处方' }}
        </el-button>
        <el-button @click="clearDrugs">重置处方</el-button>
      </div>
    </div>

    <el-card class="panel submitted-rx-panel" v-loading="loadingPrescriptions">
      <template #header>本诊已开处方列表</template>
      <el-table :data="submittedPrescriptions" border stripe size="small">
        <el-table-column prop="prescriptionNo" label="处方编号" min-width="150" />
        <el-table-column label="药品明细" min-width="240">
          <template #default="{ row }">{{ formatPrescriptionItems(row.items) }}</template>
        </el-table-column>
        <el-table-column label="金额(元)" width="95">
          <template #default="{ row }">{{ Number(row.totalAmount || 0).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column prop="feeStatus" label="缴费状态" width="90" />
        <el-table-column prop="auditStatus" label="审方状态" width="95" />
        <el-table-column prop="auditNote" label="审方/放行留痕" min-width="180" show-overflow-tooltip />
        <template #empty><div class="empty-hint">本次就诊暂无已开立处方</div></template>
      </el-table>
    </el-card>

    <el-dialog
      v-model="overrideDialogVisible"
      title="警示级用药风险（WARN）— 临床强制放行确认"
      width="540px"
    >
      <el-alert
        type="warning"
        show-icon
        :closable="false"
        style="margin-bottom: 12px;"
        :title="auditResult?.summary || '当前处方存在警示级用药风险，请复核风险详情后决定是否放行。'"
      />
      <el-form label-position="top">
        <el-form-item label="临床强制放行理由（必填，将记入处方审计留痕 audit_note）" required>
          <el-input
            v-model="overrideReason"
            type="textarea"
            :rows="3"
            placeholder="例如：患者肝肾功能近期复查正常，权衡临床获益大于风险，已告知不良反应监测事项"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="overrideDialogVisible = false">取消返回修改</el-button>
        <el-button type="warning" :loading="submitting" @click="confirmWarnOverrideSubmit">确认放行并开立处方</el-button>
      </template>
    </el-dialog>

    <LibraryDialog
      v-model="dialogVisible"
      v-model:keyword="keyword"
      title="添加药品"
      code-label="药品编码"
      name-label="药品名称"
      :items="libraryItems"
      @search="loadDrugLibrary"
      @select="addDrug"
    />
  </section>

  <div v-else class="empty-box">
    <el-empty description="请先在患者列表中选择一个患者" />
  </div>
</template>

<style scoped>
.diagnosis-hint {
  font-size: 12px;
  color: #475569;
}
.audit-result-panel {
  margin-top: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.audit-issues-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.audit-issue-item {
  padding: 8px 12px;
  border-radius: 6px;
  border: 1px solid #e2e8f0;
  background: #fff;
  font-size: 13px;
}
.audit-issue-item.severity-block {
  border-color: #f87171;
  background: #fef2f2;
}
.audit-issue-item.severity-warn {
  border-color: #fbbf24;
  background: #fffbeb;
}
.audit-issue-item.severity-info {
  border-color: #60a5fa;
  background: #eff6ff;
}
.audit-issue-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.audit-issue-detail {
  color: #1e293b;
  line-height: 1.5;
}
.audit-issue-suggestion {
  margin-top: 4px;
  font-size: 12px;
  color: #0369a1;
}
.audit-citations-box {
  background: #f8fafc;
  border: 1px solid var(--his-border);
  border-radius: 6px;
  padding: 8px 12px;
  font-size: 12px;
}
.audit-citations-title {
  font-weight: 600;
  color: #334155;
  margin-bottom: 6px;
}
.audit-citation-item {
  margin-bottom: 6px;
  line-height: 1.5;
}
.audit-citation-snippet {
  color: #475569;
  margin-top: 2px;
}
.submitted-rx-panel {
  margin-top: 14px;
}
</style>
