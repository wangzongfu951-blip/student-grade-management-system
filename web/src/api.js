import axios from 'axios'

// 会话由服务端 Cookie 管理，接口均使用相对路径。
export const api = axios.create({ baseURL: '/api', timeout: 10000 })

export function apiMessage(error, fallback) {
  return error?.response?.data?.message || fallback
}
