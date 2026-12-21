<script setup>
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useUnsaved } from '../use-unsaved'
import { api } from '../api'
import GlassSelect from '../components/GlassSelect.vue'
import RequestState from '../components/RequestState.vue'
import StatusBadge from '../components/StatusBadge.vue'
import { useApiAction } from '../use-api-action'
import { useResource } from '../use-resource'

const { data, status, message, reload } = useResource(() => '/teacher/appeals')
const route = useRoute()
const course = ref(String(route.query.courseId || ''))
const query = ref('')
const statusFilter = ref(course.value ? 'all' : 'PENDING')
const replyTarget = ref(null)
const replyText = ref('')
const replyStatus = ref('RESOLVED')
const notice = ref('')
const { run, pending, message: errorMessage } = useApiAction()

const statusOptions = [
  { value: 'all', label: '全部状态' },
  { value: 'PENDING', label: '待处理' },
  { value: 'PROCESSING', label: '处理中' },
  { value: 'RESOLVED', label: '已核查' },
  { value: 'REJECTED', label: '维持原成绩' },
]
const replyStatusOptions = [
  { value: 'PROCESSING', label: '处理中', hint: '已收到，正在核对' },
  { value: 'RESOLVED', label: '已核查', hint: '核查结案，不修改成绩' },
  { value: 'REJECTED', label: '维持原成绩', hint: '核对后无需调整' },
]
const labels = { PENDING: '待处理', PROCESSING: '处理中', RESOLVED: '已核查', REJECTED: '维持原成绩' }
const tones = { PENDING: 'amber', PROCESSING: 'amber', RESOLVED: 'green', REJECTED: 'neutral' }
const appeals = computed(() => data.value || [])
useUnsaved(computed(() => !!replyTarget.value && !!replyText.value.trim()), pending, '回复尚未提交，确定离开吗？')
const visible = computed(() => appeals.value.filter(item =>
  (!course.value || String(item.courseId) === course.value)
  && (statusFilter.value === 'all' || item.status === statusFilter.value)
  && [item.courseName, item.courseCode, item.studentNo, item.studentName].join(' ').toLowerCase().includes(query.value.trim().toLowerCase())))
const pendingCount = computed(() => appeals.value.filter(item => item.status === 'PENDING').length)

function refreshTickets() {
  if (replyTarget.value && !window.confirm('刷新会关闭当前回复，请先复制需保留的内容。继续吗？')) return
  replyTarget.value = null
  replyText.value = ''
  reload()
}

function startReply(appeal, nextStatus = 'RESOLVED') {
  if (pending.value || (replyTarget.value && replyText.value && !window.confirm('放弃当前回复并切换工单吗？'))) return
  replyTarget.value = appeal.id
  replyStatus.value = nextStatus
  replyText.value = appeal.reply || ''
  notice.value = ''
}

async function submitReply(appeal) {
  if (replyText.value.trim().length < 2 && replyStatus.value !== 'PROCESSING') {
    notice.value = '请填写处理说明后再提交。'
    return
  }
  const response = await run(() => api.patch(`/appeals/${appeal.id}`, {
    expectedRevision: appeal.revision, status: replyStatus.value, reply: replyText.value.trim(),
  }))
  if (!response) return
  replyTarget.value = null
  replyText.value = ''
  notice.value = '处理结果已保存，并已通知学生。'
  reload()
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy">
      <h1>成绩异议</h1>
      <p>核查回复会通知学生并留痕。已公布成绩只读，需要改分请走学校更正流程。</p>
    </div>
    <div class="page-actions">
      <button v-if="course" type="button" class="button button--soft" :disabled="!!replyTarget" @click="course = ''">查看全部课程</button>
      <label class="search-field"><input v-model="query" :disabled="!!replyTarget" type="search" aria-label="搜索异议" placeholder="姓名、学号或课程"></label>
      <GlassSelect :disabled="!!replyTarget" v-model="statusFilter" :options="statusOptions" aria-label="按处理状态筛选" />
      <button type="button" class="button button--soft" :disabled="pending" @click="refreshTickets"><i class="icon i-arrow-clockwise" aria-hidden="true"></i>刷新</button>
    </div>
  </div>
  <p v-if="notice" class="notice" role="status">{{ notice }}</p>
  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <template v-else>
    <dl class="appeal-metrics">
      <div class="panel"><dt>待处理</dt><dd>{{ pendingCount }}</dd></div>
      <div class="panel"><dt>处理中</dt><dd>{{ appeals.filter(item => item.status === 'PROCESSING').length }}</dd></div>
      <div class="panel"><dt>已结案</dt><dd>{{ appeals.filter(item => ['RESOLVED', 'REJECTED'].includes(item.status)).length }}</dd></div>
    </dl>
    <section v-if="!visible.length" class="panel problem-panel">
      <span class="problem-icon"><i class="icon i-note-pencil" aria-hidden="true"></i></span>
      <h2>{{ appeals.length ? '当前筛选下没有异议' : '暂无成绩异议' }}</h2>
      <p>{{ appeals.length ? '切换状态查看其他工单。' : '学生在课程与成绩页面提交异议后会出现在这里。' }}</p>
    </section>
    <ul v-else class="appeal-list">
      <li v-for="appeal in visible" :key="appeal.id" class="panel appeal-item">
        <header class="appeal-item-head">
          <div>
            <strong>#{{ appeal.id }} · {{ appeal.studentName }} <small class="mono">{{ appeal.studentNo }}</small></strong>
            <small class="muted">{{ appeal.courseName }} · {{ appeal.courseCode }} · {{ appeal.termName }}</small>
          </div>
          <StatusBadge :label="labels[appeal.status]" :tone="tones[appeal.status]" />
        </header>
        <p class="appeal-reason">{{ appeal.reason }}</p>
        <div class="appeal-meta">
          <span>当前成绩 <strong class="mono">{{ appeal.score ?? '—' }}</strong></span>
          <span class="muted">提交于 {{ appeal.createdAt }}</span>
        </div>
        <p v-if="appeal.reply" class="appeal-reply"><strong>处理说明</strong>{{ appeal.reply }}</p>

        <template v-if="replyTarget === appeal.id">
          <div class="appeal-form">
            <GlassSelect :disabled="pending" v-model="replyStatus" :options="replyStatusOptions" aria-label="处理结果" />
            <textarea :disabled="pending" aria-label="教师回复" v-model="replyText" rows="3" maxlength="500" placeholder="填写核查依据和后续建议，学生会收到通知"></textarea>
            <p v-if="errorMessage" class="form-alert" role="alert">{{ errorMessage }}</p>
            <div class="appeal-actions">
              <button type="button" class="button button--text" :disabled="pending" @click="replyTarget = null">取消</button>
              <button type="button" class="button button--dark" :disabled="pending" @click="submitReply(appeal)">
                {{ pending ? '提交中…' : '保存处理结果' }}
              </button>
            </div>
          </div>
        </template>
        <div v-else-if="['PENDING', 'PROCESSING'].includes(appeal.status)" class="appeal-actions">
          <button type="button" class="button button--text" @click="startReply(appeal, 'PROCESSING')">标记处理中</button>
          <button type="button" class="button button--dark" @click="startReply(appeal, 'RESOLVED')">处理并反馈</button>
        </div>
      </li>
    </ul>
  </template>
</template>

<style scoped>
.appeal-metrics { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; margin-bottom: var(--gap); }
.appeal-metrics > div { padding: 14px 18px; border-radius: 18px; }
.appeal-metrics dt { color: var(--muted); font-size: 12px; }
.appeal-metrics dd { font-size: 27px; font-weight: 640; font-variant-numeric: tabular-nums; }
.appeal-list { display: grid; gap: 12px; margin: 0; padding: 0; list-style: none; }
.appeal-item { display: grid; gap: 9px; padding: 16px 18px; }
.appeal-item-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; }
.appeal-item-head > div { display: grid; }
.appeal-item-head small { color: var(--muted); font-size: 11px; }
.appeal-reason { padding: 9px 11px; border-radius: 11px; background: var(--glass-control, #f4f6f1); font-size: 13px; overflow-wrap: anywhere; }
.appeal-meta { display: flex; flex-wrap: wrap; gap: 8px 18px; font-size: 12px; color: var(--muted); }
.appeal-reply { display: grid; gap: 2px; font-size: 12px; padding: 8px 11px; border-radius: 11px; background: #eaf4e380; }
.appeal-form { display: grid; gap: 8px; padding-top: 4px; }
.appeal-form textarea { width: 100%; padding: 9px 10px; border: 1px solid var(--glass-edge, var(--line)); border-radius: 10px; background: var(--glass-control, #fff); color: var(--ink); font: inherit; resize: vertical; }
.appeal-actions { display: flex; justify-content: flex-end; gap: 6px; }
@media (max-width: 620px) { .appeal-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
