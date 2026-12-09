import { defineStore } from 'pinia'
import { ref, shallowRef } from 'vue'
import { api } from './api'

export const useSession = defineStore('session', () => {
  const user = shallowRef(null)
  const status = ref('checking')
  const notice = ref('')
  const busy = ref(false)
  let revision = 0
  let pendingCheck

  function authenticate(account) {
    user.value = account
    status.value = 'authenticated'
    notice.value = ''
  }

  function clear(message = '') {
    // 让退出之前开始的身份请求无法重新恢复账号。
    revision += 1
    pendingCheck = undefined
    user.value = null
    status.value = 'anonymous'
    notice.value = message
  }

  function verify() {
    if (busy.value) return Promise.resolve(status.value)
    if (pendingCheck) return pendingCheck
    const current = revision
    const hadSession = Boolean(user.value)
    status.value = 'checking'
    pendingCheck = api.get('/auth/me').then(({ data }) => {
      if (current === revision) authenticate(data)
    }).catch(error => {
      if (current !== revision) return
      if (error.response?.status === 401) clear(hadSession ? '会话已过期，请重新登录。' : '')
      else {
        user.value = null
        status.value = 'error'
      }
    }).finally(() => {
      if (current === revision) pendingCheck = undefined
    }).then(() => status.value)
    return pendingCheck
  }

  async function login(credentials) {
    busy.value = true
    revision += 1
    pendingCheck = undefined
    try {
      const { data } = await api.post('/auth/login', credentials)
      authenticate(data)
      return data
    } finally {
      busy.value = false
    }
  }

  async function logout() {
    busy.value = true
    revision += 1
    pendingCheck = undefined
    status.value = 'checking'
    try {
      await api.post('/auth/logout')
      clear()
    } catch (error) {
      if (error.response?.status === 401) clear()
      else {
        status.value = 'authenticated'
        throw error
      }
    } finally {
      busy.value = false
    }
  }

  return { user, status, notice, busy, verify, login, logout, clear }
})

export function homeRoute(account) {
  return account?.role === 'STUDENT' ? 'student-dashboard' : 'teacher-dashboard'
}
