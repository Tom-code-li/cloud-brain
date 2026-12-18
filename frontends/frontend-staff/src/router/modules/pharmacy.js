import DispatchManagement from '../../views/pharmacy/DispatchManagement.vue';
import PharmacyRefundManagement from '../../views/pharmacy/RefundManagement.vue';
import StockManagement from '../../views/pharmacy/StockManagement.vue';

// Track C Exclusive Route Module (Pharmacy Workbench)
export const pharmacyRoutes = [
  { path: 'pharmacy/dispatch', name: 'pharmacy-dispatch', component: DispatchManagement, meta: { menuKey: 'pharmacy-dispatch', role: 'pharmacy' } },
  { path: 'pharmacy/refund', name: 'pharmacy-refund', component: PharmacyRefundManagement, meta: { menuKey: 'pharmacy-refund', role: 'pharmacy' } },
  { path: 'pharmacy/stock', name: 'pharmacy-stock', component: StockManagement, meta: { menuKey: 'pharmacy-stock', role: 'pharmacy' } }
];
