import { beforeEach, describe, expect, it, vi } from 'vitest';
import fs from 'node:fs';

const http = {
  get: vi.fn(),
  post: vi.fn()
};

vi.mock('../../src/api/http.js', () => ({ http }));

describe('Track B outpatient API & view upgrades', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('supports new Track B APIs and rejects non-zero business error codes', async () => {
    http.get.mockResolvedValueOnce({ data: { code: 0, data: [{ prescriptionId: 1, items: [] }] } });
    http.post
      .mockResolvedValueOnce({ data: { code: 0, data: { riskLevel: 'PASS', blocked: false } } })
      .mockResolvedValueOnce({ data: { code: 0, data: { degraded: true, draft: {} } } })
      .mockResolvedValueOnce({ data: { code: 0, data: { diagnosisDraft: '肺炎' } } })
      .mockResolvedValueOnce({ data: { code: 409, message: '高危处方拦截' } });

    const {
      fetchPrescriptions,
      auditPrescription,
      extractVoiceToEmrJson,
      analyzePostReportAi,
      submitPrescription
    } = await import('../../src/api/outpatient.js');

    const rxList = await fetchPrescriptions({ visitId: 1 });
    expect(http.get).toHaveBeenCalledWith('/prescriptions', { params: { visitId: 1 } });
    expect(rxList.data.list).toHaveLength(1);

    await auditPrescription({ visitId: 1, items: [] });
    expect(http.post).toHaveBeenNthCalledWith(1, '/ai/prescription/audit', { visitId: 1, items: [] }, { timeout: 60000 });

    await extractVoiceToEmrJson({ visitId: 1, dialogue: '患者：发热2天' });
    expect(http.post).toHaveBeenNthCalledWith(
      2,
      '/ai/emr/voice-to-emr',
      { visitId: 1, dialogue: '患者：发热2天' },
      { timeout: 90000 }
    );

    await analyzePostReportAi({ visitId: 1, patientId: 1 });
    expect(http.post).toHaveBeenNthCalledWith(
      3,
      '/ai/emr/post-report-analysis',
      { visitId: 1, patientId: 1 },
      { timeout: 90000 }
    );

    await expect(submitPrescription({ visitId: 1, items: [] })).rejects.toThrow('高危处方拦截');
  });

  it('MedicalHomeView includes pre-triage relay card, voice-to-emr drawer, sourceQuote highlight, and recordId writeback', () => {
    const source = fs.readFileSync('src/views/MedicalHomeView.vue', 'utf8');
    expect(source).toContain('encounterContext');
    expect(source).toContain('applyPreTriageToRecord(false)');
    expect(source).toContain('applyPreTriageToRecord(true)');
    expect(source).toContain('extractVoiceToEmrJson');
    expect(source).toContain('extractVoiceToEmrAudio');
    expect(source).toContain('emr-quote-mark');
    expect(source).toContain('is-low-confidence');
    expect(source).toContain('returnedRecordId');
    expect(source).toContain('resolveNumericPatientId');
  });

  it('PrescriptionDetailView computes price*count, supports batch delete, smart audit BLOCK/WARN/PASS, RAG citations, and submitted rx list', () => {
    const source = fs.readFileSync('src/views/PrescriptionDetailView.vue', 'utf8');
    expect(source).toContain('Number(item.price || 0) * Number(item.count || 1)');
    expect(source).toContain('removeSelectedDrugs');
    expect(source).toContain('medicalRecord.value.finalDiagnosis || medicalRecord.value.diagnosisText');
    expect(source).toContain('auditPrescriptionApi');
    expect(source).toContain('isAuditBlocked');
    expect(source).toContain('overrideDialogVisible');
    expect(source).toContain('auditResult.citations');
    expect(source).toContain('fetchPrescriptions');
  });

  it('AiReportDetailView syncs doctor opinion without blocking diagnosis on AI call, and FeeQueryView uses v-model search', () => {
    const reportSource = fs.readFileSync('src/views/AiReportDetailView.vue', 'utf8');
    expect(reportSource).toContain('analyzePostReportAi');
    expect(reportSource).toContain('patientStore.setAiDiagnosisResult(value)');
    expect(reportSource).not.toContain(':disabled="!aiDiagnosisResult"');

    const feeSource = fs.readFileSync('src/views/FeeQueryView.vue', 'utf8');
    expect(feeSource).toContain('v-model="search.medicalNo"');
    expect(feeSource).toContain('v-model="search.name"');
  });
});
