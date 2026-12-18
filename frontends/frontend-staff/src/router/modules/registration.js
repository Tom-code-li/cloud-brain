import RegistrationDashboard from '../../views/registration/RegistrationDashboard.vue';
import OfflineRegistration from '../../views/registration/OfflineRegistration.vue';
import OnlineRegistrationConfirm from '../../views/registration/OnlineRegistrationConfirm.vue';
import FeeManagement from '../../views/registration/FeeManagement.vue';
import FeeManagementDetail from '../../views/registration/FeeManagementDetail.vue';
import RegistrationFeeQuery from '../../views/registration/FeeQuery.vue';
import RefundManagement from '../../views/registration/RefundManagement.vue';

// Track D Exclusive Route Module (Registration & Unified Billing Workbench)
export const registrationRoutes = [
  { path: 'registration', redirect: '/registration/dashboard' },
  { path: 'registration/dashboard', name: 'registration-dashboard', component: RegistrationDashboard, meta: { menuKey: 'registration-dashboard', role: 'registration' } },
  { path: 'registration/offline', name: 'offline-registration', component: OfflineRegistration, meta: { menuKey: 'offline-registration', role: 'registration' } },
  { path: 'registration/online-confirm', name: 'online-registration-confirm', component: OnlineRegistrationConfirm, meta: { menuKey: 'online-registration-confirm', role: 'registration' } },
  { path: 'registration/fee-management', name: 'registration-fee-management', component: FeeManagement, meta: { menuKey: 'registration-fee-management', role: 'registration' } },
  { path: 'registration/fee-management/:patientId', name: 'registration-fee-management-detail', component: FeeManagementDetail, meta: { menuKey: 'registration-fee-management', role: 'registration' } },
  { path: 'registration/fee-query', name: 'registration-fee-query', component: RegistrationFeeQuery, meta: { menuKey: 'registration-fee-query', role: 'registration' } },
  { path: 'registration/refund', name: 'registration-refund-management', component: RefundManagement, meta: { menuKey: 'registration-refund-management', role: 'registration' } }
];
