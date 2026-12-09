<script setup>
import { computed, ref } from 'vue'
import { api } from '../api'
import RequestState from '../components/RequestState.vue'
import { useApiAction } from '../use-api-action'
import { useResource } from '../use-resource'
import { useSession } from '../session'

const session = useSession()
const { data, status, message, reload } = useResource(() => '/account')
const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const notice = ref('')
const { run, pending, message: errorMessage, fieldErrors } = useApiAction()
const roleLabel = computed(() => (session.user?.role === 'TEACHER' ? '教师' : '学生'))
const accountLabel = computed(() => (session.user?.role === 'TEACHER' ? '工号' : '学号'))

async function changePassword() {
  notice.value = ''
  if (newPassword.value !== confirmPassword.value) {
    notice.value = '两次输入的新密码不一致。'
    return
  }
  const response = await run(() => api.post('/account/password', {
    currentPassword: currentPassword.value,
    newPassword: newPassword.value,
  }))
  if (!response) return
  currentPassword.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
  notice.value = '密码已更新，下次登录请使用新密码。'
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy">
      <h1>个人资料</h1>
      <p>查看本人账号信息并维护登录密码。</p>
    </div>
  </div>
  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <div v-else class="profile-grid">
    <section class="olive-card profile-card">
      <header><h2>基本信息</h2><span class="badge">{{ roleLabel }}</span></header>
      <dl>
        <div><dt>姓名</dt><dd>{{ data.displayName }}</dd></div>
        <div><dt>{{ accountLabel }}</dt><dd class="mono">{{ data.username }}</dd></div>
        <div><dt>身份</dt><dd>{{ roleLabel }}</dd></div>
      </dl>
      <p class="profile-note">
        账号由教务统一创建，姓名与学号如有误请联系任课教师或教务修改；系统不提供自助注册与密码找回。
      </p>
    </section>
    <section class="panel password-card">
      <div class="panel-heading"><div><h2>修改密码</h2><p>新密码 6—32 个字符，修改后当前会话保持登录</p></div></div>
      <form class="password-form" @submit.prevent="changePassword">
        <div class="field">
          <label for="current-password">当前密码</label>
          <input id="current-password" v-model="currentPassword" type="password" autocomplete="current-password"
                 required minlength="6" maxlength="32" :aria-invalid="fieldErrors.currentPassword ? 'true' : undefined">
          <small v-if="fieldErrors.currentPassword" class="danger-text">{{ fieldErrors.currentPassword }}</small>
        </div>
        <div class="field">
          <label for="new-password">新密码</label>
          <input id="new-password" v-model="newPassword" type="password" autocomplete="new-password"
                 required minlength="6" maxlength="32" :aria-invalid="fieldErrors.newPassword ? 'true' : undefined">
          <small v-if="fieldErrors.newPassword" class="danger-text">{{ fieldErrors.newPassword }}</small>
        </div>
        <div class="field">
          <label for="confirm-password">确认新密码</label>
          <input id="confirm-password" v-model="confirmPassword" type="password" autocomplete="new-password"
                 required minlength="6" maxlength="32">
        </div>
        <p v-if="notice" class="notice" role="status">{{ notice }}</p>
        <p v-if="errorMessage && !fieldErrors.currentPassword && !fieldErrors.newPassword" class="form-alert" role="alert">{{ errorMessage }}</p>
        <div class="profile-actions">
          <button type="submit" class="button button--dark" :disabled="pending">{{ pending ? '提交中…' : '保存新密码' }}</button>
        </div>
      </form>
    </section>
  </div>
</template>

<style scoped>
.profile-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1.1fr); gap: var(--gap); align-items: start; }
.profile-card { padding: 20px 22px; display: grid; gap: 14px; }
.profile-card header { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding-bottom: 10px; border-bottom: 1px solid var(--line); }
.profile-card header h2 { font-size: 15px; }
.profile-card dl { display: grid; gap: 2px; margin: 0; }
.profile-card dl > div { display: grid; grid-template-columns: 88px minmax(0, 1fr); align-items: baseline; gap: 10px; padding: 9px 0; border-bottom: 1px dashed var(--line); }
.profile-card dl > div:last-child { border-bottom: 0; }
.profile-card dt { color: var(--muted); font-size: 12px; }
.profile-card dd { margin: 0; font-weight: 600; overflow-wrap: anywhere; }
.profile-note { padding-top: 12px; border-top: 1px dashed var(--line); font-size: 12px; color: var(--muted); line-height: 1.7; }
.password-card .panel-heading { padding: 18px 20px 10px; border-bottom: 1px solid var(--line); }
.password-form { display: grid; gap: 14px; padding: 16px 20px 20px; }
.profile-actions { display: flex; justify-content: flex-end; }
@media (max-width: 860px) { .profile-grid { grid-template-columns: minmax(0, 1fr); } }
</style>
