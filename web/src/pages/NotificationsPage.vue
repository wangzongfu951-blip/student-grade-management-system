<script setup>
import { computed, inject, ref } from 'vue'
import RequestState from '../components/RequestState.vue'
import StatusBadge from '../components/StatusBadge.vue'
import { api } from '../api'
import { useApiAction } from '../use-api-action'
import { useResource } from '../use-resource'
import { useSession } from '../session'

const session = useSession()
const refreshInbox = inject('refreshNotifications', () => {})
const { data, status, message, reload } = useResource(() => '/notifications')
const { run, pending, message: actionMessage } = useApiAction()
const category = ref('all')
const unreadOnly = ref(false)
const notice = ref('')
const filters = [['all', '全部通知'], ['GRADE_FAILED', '成绩预警'], ['COURSE_NOTICE', '课程通知'], ['GRADE_APPEAL', '成绩异议']]
const notifications = computed(() => Array.isArray(data.value) ? data.value : [])
const unreadCount = computed(() => notifications.value.filter(item => !item.readAt).length)
const visible = computed(() => notifications.value.filter(item => (
  (category.value === 'all' || item.category === category.value) && (!unreadOnly.value || !item.readAt)
)))
const targetRoute = computed(() => ({ name: session.user?.role === 'STUDENT' ? 'student-courses' : 'courses' }))
const targetLabel = computed(() => session.user?.role === 'STUDENT' ? '查看我的成绩' : '查看我的授课')

function categoryName(value) {
  return filters.find(([category]) => category === value)?.[1] || '系统通知'
}

function destination(item) {
  if (session.user.role === 'STUDENT') return { name: 'student-grade', params: { courseId: item.courseId } }
  if (item.category === 'GRADE_APPEAL') return { name: 'appeals', query: { courseId: item.courseId } }
  return { name: 'analytics', query: { courseId: item.courseId } }
}

function clearFilters() {
  category.value = 'all'
  unreadOnly.value = false
}

function refresh() {
  notice.value = ''
  reload()
  refreshInbox()
}

async function markRead(item) {
  if (item.readAt || pending.value) return
  notice.value = ''
  const response = await run(() => api.patch(`/notifications/${item.id}/read`))
  if (!response) return
  data.value = notifications.value.map(row => row.id === item.id ? { ...row, readAt: new Date().toISOString() } : row)
  refreshInbox()
}

async function markAllRead() {
  if (!unreadCount.value || pending.value) return
  notice.value = ''
  const response = await run(() => api.post('/notifications/read-all'))
  if (!response) return
  const readAt = new Date().toISOString()
  data.value = notifications.value.map(item => item.readAt ? item : { ...item, readAt })
  refreshInbox()
  notice.value = '全部通知已标为已读。'
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy"><h1>通知中心</h1><p>查看课程公告、成绩异议、预警与补考安排。</p></div>
    <div class="page-actions">
      <RouterLink class="button button--soft" :to="targetRoute">{{ targetLabel }}<i class="icon i-arrow-right" aria-hidden="true"></i></RouterLink>
      <button class="button button--soft" type="button" @click="refresh"><i class="icon i-arrow-clockwise" aria-hidden="true"></i>刷新</button>
    </div>
  </div>

  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="refresh" />
  <section v-else class="panel notification-panel" aria-labelledby="notification-list-title">
    <div class="panel-heading notification-heading">
      <div><h2 id="notification-list-title">消息列表</h2><p>最近 100 条通知 · {{ unreadCount }} 条未读</p></div>
      <button class="button button--soft" type="button" :disabled="!unreadCount || pending" @click="markAllRead">
        <i class="icon i-check-circle" aria-hidden="true"></i>{{ pending ? '正在处理…' : '全部已读' }}
      </button>
    </div>

    <div class="notification-filters">
      <div class="segmented" role="group" aria-label="按通知类型筛选">
        <button v-for="[value, label] in filters" :key="value" type="button"
                :aria-pressed="category === value" @click="category = value">{{ label }}</button>
      </div>
      <button class="button button--soft unread-filter" type="button" :aria-pressed="unreadOnly" @click="unreadOnly = !unreadOnly">
        仅看未读<span>{{ unreadCount }}</span>
      </button>
    </div>

    <p v-if="actionMessage" class="form-alert notification-feedback" role="alert">{{ actionMessage }}</p>
    <p v-if="notice" class="notification-feedback notification-success" role="status">{{ notice }}</p>

    <ul v-if="visible.length" class="notification-list">
      <li v-for="item in visible" :key="item.id" class="notification-item" :class="{ 'notification-item--unread': !item.readAt }">
        <span class="notification-symbol" :class="`notification-symbol--${item.category === 'GRADE_FAILED' ? 'warning' : 'course'}`">
          <i class="icon" :class="item.category === 'GRADE_FAILED' ? 'i-warning-circle' : 'i-book-open'" aria-hidden="true"></i>
        </span>
        <div class="notification-body">
          <div class="notification-title">
            <StatusBadge :label="categoryName(item.category)" :tone="item.category === 'GRADE_FAILED' ? 'red' : 'green'" />
            <h3>{{ item.title }}</h3>
            <span v-if="!item.readAt" class="unread-dot"><span class="sr-only">未读</span></span>
          </div>
          <p class="notification-content">{{ item.content }}</p>
          <div class="notification-meta">
            <span v-if="item.courseName">{{ item.courseName }}</span>
            <span v-if="item.category === 'GRADE_FAILED'">{{ item.makeupAt ? `补考时间：${item.makeupAt}` : '补考时间待学院安排' }}</span>
            <span>{{ item.createdAt }}</span>
            <RouterLink v-if="item.courseId" class="button button--text" :to="destination(item)">
              {{ session.user.role === 'STUDENT' ? '查看课程与成绩' : item.category === 'GRADE_APPEAL' ? '查看异议' : '查看分析' }} →
            </RouterLink>
          </div>
        </div>
        <div class="notification-action">
          <button v-if="!item.readAt" class="button button--text" type="button" :disabled="pending" @click="markRead(item)">标为已读</button>
          <span v-else class="read-state"><i class="icon i-check-circle" aria-hidden="true"></i>已读</span>
        </div>
      </li>
    </ul>
    <div v-else class="problem-panel notification-empty">
      <span class="problem-icon"><i class="icon i-tray" aria-hidden="true"></i></span>
      <h2>{{ notifications.length ? '没有匹配的通知' : '暂无通知' }}</h2>
      <p>{{ notifications.length ? '尝试清除类型与仅未读筛选。' : '成绩预警和课程公告会显示在这里。' }}</p>
      <button v-if="notifications.length" class="button button--soft" type="button" @click="clearFilters">清除筛选</button>
    </div>
  </section>
</template>

<style scoped>
.notification-panel { overflow: hidden; }
.notification-heading { padding: 18px 20px 14px; }
.notification-filters { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 0 20px 16px; }
.notification-filters .segmented { margin-bottom: 0; }
.unread-filter { flex: none; white-space: nowrap; }
.unread-filter[aria-pressed="true"] { background: #e7eddf; color: #35452d; }
.unread-filter span { min-width: 20px; padding: 1px 6px; border-radius: 10px; background: #ffffff9e; font-size: 11px; text-align: center; }
.notification-feedback { margin: 0 20px 14px; }
.notification-success { padding: 9px 11px; border-radius: 9px; background: #edf2e7; color: #405436; font-size: 12px; }
.notification-list { margin: 0; padding: 0; border-top: 1px solid var(--line); list-style: none; }
.notification-item { display: flex; align-items: flex-start; gap: 14px; padding: 18px 20px; border-bottom: 1px solid var(--line); }
.notification-item:last-child { border-bottom: 0; }
.notification-item--unread { background: #f4f7ef9e; }
.notification-symbol { display: grid; place-items: center; flex: none; width: 38px; height: 38px; border-radius: 12px; font-size: 19px; }
.notification-symbol--warning { background: #f5e5e1; color: #963c32; }
.notification-symbol--course { background: #e7eedf; color: #465c35; }
.notification-body { min-width: 0; flex: 1; }
.notification-title { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.notification-title h3 { font-size: 15px; line-height: 1.45; overflow-wrap: anywhere; }
.unread-dot { flex: none; width: 7px; height: 7px; border-radius: 50%; background: #a14c3f; }
.notification-content { margin-top: 9px; color: #36433a; line-height: 1.7; white-space: pre-wrap; overflow-wrap: anywhere; }
.notification-meta { display: flex; flex-wrap: wrap; gap: 5px 14px; margin-top: 9px; color: var(--muted); font-size: 12px; }
.notification-action { flex: none; margin-left: auto; }
.read-state { display: inline-flex; align-items: center; gap: 5px; padding: 6px 8px; color: var(--muted); font-size: 12px; }
.notification-empty { border-top: 1px solid var(--line); }
@media (max-width: 640px) {
  .notification-filters { align-items: stretch; flex-direction: column; }
  .notification-filters .segmented { display: grid; grid-template-columns: repeat(3, 1fr); }
  .unread-filter { align-self: flex-start; }
  .notification-item { flex-wrap: wrap; gap: 11px; padding: 16px; }
  .notification-action { width: 100%; margin-left: 49px; }
}
</style>
