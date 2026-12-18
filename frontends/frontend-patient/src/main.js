import { createApp } from 'vue'
import axios from 'axios'
import App from './App.vue'
import router from './router'
import ElementPlus from 'element-plus'
import 'element-plus/theme-chalk/index.css'
import './assets/patient-theme.css'

// Attach unified JWT Bearer token on all patient portal requests routed through cloud-gateway (:9000)
axios.interceptors.request.use((config) => {
  const token = sessionStorage.getItem('patient_token') || localStorage.getItem('patient_token')
  if (token) {
    config.headers = config.headers || {}
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

axios.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error?.response?.status === 401) {
      sessionStorage.removeItem('patient_token')
      sessionStorage.removeItem('userId')
      sessionStorage.removeItem('patientId')
      localStorage.removeItem('patient_token')
      if (router.currentRoute.value?.path !== '/') {
        router.push('/')
      }
    }
    return Promise.reject(error)
  }
)

createApp(App).use(router).use(ElementPlus).mount('#app')
