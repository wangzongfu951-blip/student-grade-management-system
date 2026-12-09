import { createPinia } from 'pinia'
import { createApp } from 'vue'
import App from './App.vue'
import { router } from './router'
import './styles/assets/icons.css'
import './styles/prototype.css'
import './styles/web.css'

createApp(App).use(createPinia()).use(router).mount('#app')
