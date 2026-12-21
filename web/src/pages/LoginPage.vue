<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { apiMessage } from '../api'
import { homeRoute, useSession } from '../session'

const session = useSession()
const router = useRouter()
const username = ref('')
const password = ref('')
const reveal = ref(false)
const message = ref('')

// 演示入口：一键带入演示账号并登录，真实凭据仍由服务端校验。
const demoAccounts = import.meta.env.VITE_DEMO_LOGIN === 'true' ? [
  { role: '教师端', label: '王老师', icon: 'chalkboard-teacher', username: 'T1001', password: '123456' },
  { role: '学生端', label: '张一', icon: 'student', username: '24068240101', password: '240101' },
] : []

async function signIn(demoAccount) {
  if (session.busy) return
  message.value = ''
  session.notice = ''
  const credentials = demoAccount ? { username: demoAccount.username, password: demoAccount.password }
    : { username: username.value.trim(), password: password.value }
  if (!credentials.username || !credentials.password) {
    message.value = '请输入账号和密码。'
    return
  }
  try {
    const account = await session.login(credentials)
    password.value = ''
    await router.replace({ name: homeRoute(account) })
  } catch (error) {
    message.value = apiMessage(error, '暂时无法登录，请稍后重试。')
  }
}
</script>

<template>
  <main id="main-content" class="login-layout" tabindex="-1">
    <section class="panel login-panel" aria-labelledby="login-title">
      <p class="login-kicker">高校成绩管理系统</p>
      <h1 id="login-title">登录</h1>
      <p class="login-subtitle">教师使用工号，学生使用学号。系统将根据账号进入对应工作台。</p>
      <form novalidate :aria-busy="session.busy" @submit.prevent="signIn()">
        <p v-if="message || session.notice" class="form-alert" role="alert">
          <i class="icon i-info" aria-hidden="true"></i>{{ message || session.notice }}
        </p>
        <label class="field">
          <span>账号</span>
          <input v-model="username" name="username" autocomplete="username" autocapitalize="off" spellcheck="false"
                 placeholder="输入工号或学号" maxlength="32" required>
        </label>
        <div class="field">
          <label for="login-password">密码</label>
          <div class="password-field">
            <input id="login-password" v-model="password" name="password" :type="reveal ? 'text' : 'password'"
                   autocomplete="current-password" placeholder="输入密码" maxlength="32" required>
            <button type="button" class="icon-button" :aria-label="reveal ? '隐藏密码' : '显示密码'" @click="reveal = !reveal">
              <i class="icon" :class="reveal ? 'i-eye-slash' : 'i-eye'" aria-hidden="true"></i>
            </button>
          </div>
        </div>
        <button type="submit" class="button button--dark login-submit" :disabled="session.busy">
          <i class="icon i-arrow-right" aria-hidden="true"></i>{{ session.busy ? '登录中…' : '登录' }}
        </button>
      </form>
      <div v-if="demoAccounts.length" class="quick-login">
        <div class="quick-head">
          <span>快捷演示</span>
          <small>选择身份，一键进入对应端</small>
        </div>
        <div class="quick-grid">
          <button v-for="account in demoAccounts" :key="account.username" type="button" class="quick-card"
                  :disabled="session.busy" @click="signIn(account)">
            <span class="quick-icon"><i class="icon" :class="`i-${account.icon}`" aria-hidden="true"></i></span>
            <span class="quick-copy">
              <strong>{{ account.role }}</strong>
              <small>{{ account.label }} · <span class="mono">{{ account.username }}</span></small>
            </span>
          </button>
        </div>
        <p class="quick-note">演示环境使用样例数据。可在不同浏览器会话分别体验教师与学生。</p>
      </div>
    </section>
  </main>
</template>

<style scoped>
.login-kicker { margin-bottom: 8px; color: #275e56; font-size: 13px; font-weight: 650; letter-spacing: .08em; }
.login-subtitle { margin-top: 8px; color: var(--muted); font-size: 13px; line-height: 1.7; }
.login-panel input { font-size: 16px; }

.quick-login { margin-top: 18px; padding-top: 16px; border-top: 1px solid var(--line); display: grid; gap: 10px; }
.quick-head { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; }
.quick-head span { font-size: 13px; font-weight: 640; color: var(--ink); }
.quick-head small { font-size: 11px; color: var(--muted); }
.quick-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; align-items: stretch; }
.quick-card { display: flex; align-items: center; gap: 9px; height: 100%; padding: 11px 12px; border: 1px solid var(--glass-edge, var(--line)); border-radius: 13px; background: var(--glass-control, #fafbf8); box-shadow: var(--glass-inset, none); color: inherit; text-align: left; transition: transform .15s ease, border-color .15s ease, background .15s ease; }
.quick-card:hover:not(:disabled) { background: var(--glass-surface, #fff); border-color: #8fae9f; transform: translateY(-1px); }
.quick-card:disabled { opacity: .6; cursor: not-allowed; }
.quick-icon { display: grid; place-items: center; flex: none; width: 32px; height: 32px; border-radius: 10px; background: #e8efe6; color: #3f6250; font-size: 17px; }
.quick-copy { display: grid; gap: 1px; min-width: 0; }
.quick-copy strong { font-size: 13px; font-weight: 640; }
.quick-copy small { font-size: 11px; color: var(--muted); white-space: nowrap; }
.quick-note { font-size: 11px; color: var(--muted); line-height: 1.6; }
@media (max-width: 520px) { .quick-grid { grid-template-columns: minmax(0, 1fr); } }
</style>
