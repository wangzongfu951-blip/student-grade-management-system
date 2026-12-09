import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  // 由开发服务器代理接口，浏览器始终使用同源 Cookie。
  const env = loadEnv(mode, process.cwd(), '')
  const proxy = { '/api': `http://127.0.0.1:${env.SERVER_PORT || 8080}` }
  return { plugins: [vue()], server: { proxy }, preview: { proxy } }
})
