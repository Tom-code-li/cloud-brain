<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import { ElMessage } from 'element-plus';
import PageHeader from '../components/PageHeader.vue';
import PatientBanner from '../components/PatientBanner.vue';
import { fetchFeeOrders, fetchPatients } from '../api/outpatient.js';
import { usePatientStore } from '../stores/patientStore.js';

const patientStore = usePatientStore();
const patient = computed(() => patientStore.state.activePatient);
const loading = ref(false);
const feeItems = ref([]);
const search = reactive({
  medicalNo: patientStore.state.activePatient?.id || '',
  name: patientStore.state.activePatient?.name || ''
});
const total = computed(() => feeItems.value.reduce((sum, item) => sum + Number(item.amount || 0), 0));

async function resolveTargetVisitId() {
  const medicalNo = search.medicalNo.trim();
  const name = search.name.trim();
  const currentPatient = patient.value;
  const currentVisitId = patientStore.state.medicalRecord?.visitId || patientStore.state.visit?.visitId;

  const matchesCurrent = currentPatient
    && (!medicalNo || medicalNo === String(currentPatient.id || ''))
    && (!name || name === String(currentPatient.name || ''));

  if (matchesCurrent && currentVisitId) {
    return currentVisitId;
  }

  if (medicalNo || name) {
    const res = await fetchPatients({ medicalNo, name });
    const matched = (res.data.list || []).find((item) => item.visitId);
    if (!matched) {
      return null;
    }
    await patientStore.selectPatient(matched);
    return matched.visitId;
  }

  return currentVisitId || null;
}

async function loadFeeOrders() {
  loading.value = true;
  try {
    await patientStore.ensurePatientHydrated();
    const visitId = await resolveTargetVisitId();
    if (!visitId) {
      feeItems.value = [];
      return;
    }
    const res = await fetchFeeOrders({ visitId });
    feeItems.value = (res.data.list || []).flatMap((order) =>
      (order.items || []).map((item) => ({
        name: item.itemName,
        price: item.unitPrice,
        type: item.itemType,
        spec: item.itemSpec,
        count: item.quantity,
        amount: item.amount,
        time: order.createdAt,
        status: item.status
      }))
    );
  } catch (error) {
    ElMessage.error(error?.message || '查询费用记录失败');
  } finally {
    loading.value = false;
  }
}

function resetSearch() {
  search.medicalNo = patient.value?.id || '';
  search.name = patient.value?.name || '';
  loadFeeOrders();
}

onMounted(loadFeeOrders);
</script>

<template>
  <section>
    <PatientBanner v-if="patient" :patient="patient" />
    <PageHeader title="费用查询" description="查询患者检查、检验和处方费用记录。">
      <el-tag effect="light" type="primary">项目金额：{{ total.toFixed(2) }} 元</el-tag>
    </PageHeader>

    <el-card class="panel">
      <div class="search-grid">
        <el-input v-model="search.medicalNo" clearable placeholder="请输入病历号" />
        <el-input v-model="search.name" clearable placeholder="患者名" />
        <div class="search-actions">
          <el-button type="primary" :loading="loading" @click="loadFeeOrders">搜索</el-button>
          <el-button @click="resetSearch">重置</el-button>
        </div>
      </div>
    </el-card>

    <el-card class="panel">
      <el-table :data="feeItems" v-loading="loading" border stripe height="430">
        <el-table-column type="selection" width="48" />
        <el-table-column prop="name" label="项目名称" min-width="180" />
        <el-table-column prop="price" label="单价" width="100">
          <template #default="{ row }">{{ Number(row.price).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column prop="type" label="类型" width="100" />
        <el-table-column prop="spec" label="规格" min-width="160" />
        <el-table-column prop="count" label="数量" width="80" />
        <el-table-column prop="time" label="开立时间" width="130" />
        <el-table-column prop="status" label="状态" width="120" />
      </el-table>
    </el-card>
  </section>
</template>
