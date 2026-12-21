<script setup>
import { computed, ref } from 'vue'
import GlassSelect from '../components/GlassSelect.vue'
import RequestState from '../components/RequestState.vue'
import { useResource } from '../use-resource'

const { data, status, message, reload } = useResource(() => '/teacher/audit-logs')
const action = ref('all')
const search = ref('')
const logs = computed(() => data.value || [])
const actionNames = {
  APPEAL_HANDLE: '处理成绩异议',
  SHEET_CONFIRM: '确认并公布成绩', MEMBER_REMOVE: '移出课程成员', CLASS_DELETE: '删除班级',
  CLASS_RENAME: '修改班级名称', STUDENT_MOVE_CLASS: '调整学生班级',
}
const targetNames = { GRADE_APPEAL: '异议工单', GRADE_SHEET: '成绩册', COURSE: '课程', CLASS: '班级', STUDENT: '学生' }
const types = computed(() => [...new Set(logs.value.map(item => item.action))])
const actionOptions = computed(() => [
  { value: 'all', label: '全部操作' },
  ...types.value.map(type => ({ value: type, label: actionNames[type] || type })),
])
const visible = computed(() => {
  const query = search.value.trim().toLowerCase()
  return logs.value.filter(item => (action.value === 'all' || item.action === action.value)
    && `${actionNames[item.action] || item.action} ${item.targetId} ${item.createdAt}`.toLowerCase().includes(query))
})
const todayCount = computed(() => {
  const today = new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai' }).format(new Date())
  return logs.value.filter(item => new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai' }).format(new Date(`${item.createdAt.replace(' ', 'T')}+08:00`)) === today).length
})
function clearFilters() { action.value = 'all'; search.value = '' }
</script>

<template>
  <div class="page-head"><div class="page-head-copy"><h1>操作留痕</h1><p>查询成绩确认、成员调整、转班等关键业务操作。</p></div><button class="button button--soft" type="button" @click="reload"><i class="icon i-arrow-clockwise"></i>刷新记录</button></div>
  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <template v-else>
    <dl class="audit-metrics"><div class="panel"><dt>已加载记录</dt><dd>{{ logs.length }}</dd></div><div class="panel"><dt>今日操作</dt><dd>{{ todayCount }}</dd></div><div class="panel"><dt>操作类型</dt><dd>{{ types.length }}</dd></div></dl>
    <section class="panel table-panel">
      <div class="panel-heading section-heading"><div><h2>审计记录</h2><p>仅展示当前教师账号产生的操作，最多保留最近 100 条</p></div><span class="muted">{{ visible.length }} 条</span></div>
      <div class="toolbar"><label class="search-field"><i class="icon i-magnifying-glass"></i><input v-model="search" type="search" placeholder="搜索操作或记录编号" aria-label="搜索审计记录"></label><GlassSelect v-model="action" :options="actionOptions" size="sm" aria-label="按操作类型筛选" /></div>
      <div v-if="visible.length" class="table-wrap"><table><thead><tr><th>时间</th><th>操作</th><th>业务对象</th><th>对象编号</th><th>流水号</th></tr></thead><tbody>
        <tr v-for="entry in visible" :key="entry.id"><td class="mono">{{ entry.createdAt }}</td><td><span class="audit-action"><i class="icon i-check-circle"></i>{{ actionNames[entry.action] || entry.action }}</span></td><td>{{ targetNames[entry.targetType] || entry.targetType }}</td><td class="mono">{{ entry.targetId }}</td><td class="mono muted">#{{ entry.id }}</td></tr>
      </tbody></table></div>
      <div v-else class="problem-panel"><span class="problem-icon"><i class="icon i-list-checks"></i></span><h2>{{ logs.length ? '没有匹配的记录' : '暂无操作记录' }}</h2><p>{{ logs.length ? '尝试调整筛选条件。' : '完成成绩确认或学生调整后，系统会自动留痕。' }}</p><button v-if="logs.length" class="button button--soft" type="button" @click="clearFilters">清除筛选</button></div>
    </section>
  </template>
</template>

<style scoped>
.audit-metrics { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; margin-bottom: 16px; }
.audit-metrics > div { padding: 15px 19px; }
.audit-metrics dt { color: var(--muted); font-size: 12px; }
.audit-metrics dd { font-size: 29px; font-weight: 650; font-variant-numeric: tabular-nums; }
.audit-action { display: inline-flex; align-items: center; gap: 7px; font-weight: 580; }
.audit-action .icon { color: #5d714c; }
@media (max-width: 560px) { .audit-metrics { gap: 8px; } .audit-metrics > div { padding: 12px; } }
</style>
