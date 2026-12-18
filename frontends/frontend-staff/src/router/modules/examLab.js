import ExamListView from '../../views/ExamListView.vue';
import ExamDetailView from '../../views/ExamDetailView.vue';
import LabListView from '../../views/LabListView.vue';
import LabDetailView from '../../views/LabDetailView.vue';

// Track D Exclusive Route Module (Medical Exam & Lab Technician Workbench)
export const examLabRoutes = [
  { path: 'exam', name: 'exam-workbench', component: ExamListView, meta: { menuKey: 'exam-workbench', role: 'exam' } },
  { path: 'exam/:orderItemId', name: 'exam-detail', component: ExamDetailView, meta: { menuKey: 'exam-workbench', role: 'exam' } },
  { path: 'lab', name: 'lab-workbench', component: LabListView, meta: { menuKey: 'lab-workbench', role: 'lab' } },
  { path: 'lab/:orderItemId', name: 'lab-detail', component: LabDetailView, meta: { menuKey: 'lab-workbench', role: 'lab' } }
];
