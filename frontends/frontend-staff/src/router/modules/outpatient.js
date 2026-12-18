import PatientView from '../../views/PatientView.vue';
import MedicalHomeView from '../../views/MedicalHomeView.vue';
import ExamRequestView from '../../views/ExamRequestView.vue';
import LabRequestView from '../../views/LabRequestView.vue';
import ConsultRecordView from '../../views/ConsultRecordView.vue';
import AiReportView from '../../views/AiReportView.vue';
import AiReportDetailView from '../../views/AiReportDetailView.vue';
import DiagnosisView from '../../views/DiagnosisView.vue';
import DiagnosisDetailView from '../../views/DiagnosisDetailView.vue';
import PrescriptionView from '../../views/PrescriptionView.vue';
import PrescriptionDetailView from '../../views/PrescriptionDetailView.vue';
import FeeQueryView from '../../views/FeeQueryView.vue';

// Track B Exclusive Route Module (Outpatient Doctor Workbench + AI EMR)
export const outpatientRoutes = [
  { path: 'patients', name: 'patient-view', component: PatientView, meta: { menuKey: 'patient-view', role: 'outpatient' } },
  { path: 'medical-home', name: 'medical-home', component: MedicalHomeView, meta: { menuKey: 'medical-home', role: 'outpatient' } },
  { path: 'exam-request', name: 'exam-req', component: ExamRequestView, meta: { menuKey: 'exam-req', role: 'outpatient' } },
  { path: 'lab-request', name: 'lab-req', component: LabRequestView, meta: { menuKey: 'lab-req', role: 'outpatient' } },
  { path: 'consult-record', name: 'consult-record', component: ConsultRecordView, meta: { menuKey: 'consult-record', role: 'outpatient' } },
  { path: 'ai-report', name: 'ai-report', component: AiReportView, meta: { menuKey: 'ai-report', role: 'outpatient' } },
  { path: 'ai-report-detail', name: 'ai-report-detail', component: AiReportDetailView, meta: { menuKey: 'ai-report', role: 'outpatient' } },
  { path: 'diagnosis', name: 'diagnosis', component: DiagnosisView, meta: { menuKey: 'diagnosis', role: 'outpatient' } },
  { path: 'diagnosis-detail', name: 'diagnosis-detail', component: DiagnosisDetailView, meta: { menuKey: 'diagnosis', role: 'outpatient' } },
  { path: 'prescription', name: 'prescription', component: PrescriptionView, meta: { menuKey: 'prescription', role: 'outpatient' } },
  { path: 'prescription-detail', name: 'prescription-detail', component: PrescriptionDetailView, meta: { menuKey: 'prescription', role: 'outpatient' } },
  { path: 'fee-query', name: 'fee-query', component: FeeQueryView, meta: { menuKey: 'fee-query', role: 'outpatient' } }
];
