import HisLayout from '../layouts/HisLayout.vue';
import LoginView from '../views/LoginView.vue';
import { outpatientRoutes } from './modules/outpatient.js';
import { examLabRoutes } from './modules/examLab.js';
import { registrationRoutes } from './modules/registration.js';
import { pharmacyRoutes } from './modules/pharmacy.js';

// Frozen in Part 1: teammates add/edit routes ONLY in their exclusive src/router/modules/<track>.js
export const routes = [
  {
    path: '/login',
    name: 'login',
    component: LoginView,
    meta: { public: true }
  },
  {
    path: '/',
    component: HisLayout,
    children: [
      { path: '', redirect: '/patients' },
      ...outpatientRoutes,
      ...examLabRoutes,
      ...registrationRoutes,
      ...pharmacyRoutes
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/'
  }
];
