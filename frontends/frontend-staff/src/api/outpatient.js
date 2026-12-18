import { http } from './http.js';

function assertBusinessSuccess(res) {
  const payload = res?.data;
  if (payload && typeof payload === 'object' && 'code' in payload && payload.code !== 0 && payload.code !== 200) {
    const error = new Error(payload.message || '业务请求失败');
    error.code = payload.code;
    error.response = res;
    throw error;
  }
  return res;
}

function normalizePatient(row) {
  return {
    ...row,
    id: row.patientNo,
    name: row.patientName,
    medicalNo: row.patientNo,
    status: row.visitStatus || row.status,
    registeredAt: row.registeredAt || null
  };
}

function normalizeListResponse(res, normalizeItem = (item) => item) {
  assertBusinessSuccess(res);
  const source = Array.isArray(res.data?.data) ? res.data.data : (res.data?.list || []);
  return {
    ...res,
    data: {
      ...res.data,
      list: source.map(normalizeItem)
    }
  };
}

export async function fetchPatients(params) {
  const res = await http.get('/outpatient/patients', {
    params: {
      patientNo: params?.medicalNo,
      patientName: params?.name,
      visitStatus: params?.visitStatus,
      visitGroup: params?.visitGroup
    }
  });

  return normalizeListResponse(res, normalizePatient);
}

export async function fetchPatientContext(patientId) {
  const res = await http.get(`/outpatient/patients/${patientId}/context`);
  return assertBusinessSuccess(res);
}

export async function fetchDiagnoses(keyword = '') {
  const res = await http.get('/diagnoses', { params: { keyword } });
  return assertBusinessSuccess(res);
}

export async function fetchExamItems(keyword = '') {
  const res = await http.get('/exam-items', { params: { keyword } });
  return normalizeListResponse(res);
}

export async function fetchLabItems(keyword = '') {
  const res = await http.get('/lab-items', { params: { keyword } });
  return normalizeListResponse(res);
}

export async function fetchDrugs(keyword = '') {
  const res = await http.get('/drugs', { params: { keyword } });
  return normalizeListResponse(res);
}

export async function fetchExamLabReports(params = {}) {
  const res = await http.get('/exam-lab-reports', { params });
  return normalizeListResponse(res);
}

export async function markExamLabReportReviewed(payload) {
  const res = await http.post('/exam-lab-reports/review', payload);
  return assertBusinessSuccess(res);
}

export async function fetchExamLabOrders(params = {}) {
  const res = await http.get('/exam-lab-orders', { params });
  assertBusinessSuccess(res);
  return {
    ...res,
    data: {
      ...res.data,
      list: Array.isArray(res.data?.data) ? res.data.data : []
    }
  };
}

export async function fetchFeeOrders(params = {}) {
  const res = await http.get('/fee-orders', { params });
  assertBusinessSuccess(res);
  return {
    ...res,
    data: {
      ...res.data,
      list: Array.isArray(res.data?.data) ? res.data.data : []
    }
  };
}

export async function fetchPrescriptions(params = {}) {
  const res = await http.get('/prescriptions', { params });
  return normalizeListResponse(res);
}

export async function saveMedicalRecord(payload) {
  const res = await http.post('/outpatient/medical-records', payload);
  return assertBusinessSuccess(res);
}

export async function startEncounter(payload) {
  const res = await http.post('/outpatient/start-encounter', payload);
  return assertBusinessSuccess(res);
}

export async function saveFinalDiagnosis(payload) {
  const res = await http.post('/outpatient/final-diagnosis', payload);
  return assertBusinessSuccess(res);
}

export async function skipExam(payload) {
  const res = await http.post('/outpatient/skip-exam', payload);
  return assertBusinessSuccess(res);
}

export async function skipLab(payload) {
  const res = await http.post('/outpatient/skip-lab', payload);
  return assertBusinessSuccess(res);
}

export async function submitExamRequest(payload) {
  const res = await http.post('/exam-request', payload);
  return assertBusinessSuccess(res);
}

export async function submitLabRequest(payload) {
  const res = await http.post('/lab-request', payload);
  return assertBusinessSuccess(res);
}

export async function submitPrescription(payload) {
  const res = await http.post('/prescriptions', payload);
  return assertBusinessSuccess(res);
}

export async function auditPrescription(payload) {
  const res = await http.post('/ai/prescription/audit', payload, {
    timeout: 60000
  });
  return assertBusinessSuccess(res);
}

export async function extractVoiceToEmrJson(payload) {
  const res = await http.post('/ai/emr/voice-to-emr', payload, {
    timeout: 90000
  });
  return assertBusinessSuccess(res);
}

export async function extractVoiceToEmrAudio(formData) {
  const res = await http.post('/ai/emr/voice-to-emr', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 120000
  });
  return assertBusinessSuccess(res);
}

export async function analyzePostReportAi(payload) {
  const res = await http.post('/ai/emr/post-report-analysis', payload, {
    timeout: 90000
  });
  return assertBusinessSuccess(res);
}

export async function fetchOutpatientAiSuggestion(payload) {
  const res = await http.post('/ai/outpatient/suggestions', payload, {
    timeout: 90000
  });
  return assertBusinessSuccess(res);
}
