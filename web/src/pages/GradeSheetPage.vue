<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { api, apiMessage } from '../api'
import ActionDialog from '../components/ActionDialog.vue'
import GlassSelect from '../components/GlassSelect.vue'
import RequestState from '../components/RequestState.vue'
import StatusBadge from '../components/StatusBadge.vue'
import { useSession } from '../session'
import { useResource } from '../use-resource'

const route = useRoute()
const router = useRouter()
const session = useSession()
const coursePath = computed(() => `/courses/${route.params.courseId}`)
const sheetPath = computed(() => `${coursePath.value}/sheets/${route.params.classId}`)
const { data: course } = useResource(() => coursePath.value)
const { data, status, message: loadMessage, reload } = useResource(() => sheetPath.value)
const sheet = ref(null)
const values = ref({})
const baseline = ref({})
const filter = ref('all')
const focusedStudent = ref(null)
const busy = ref(false)
const errorMessage = ref('')
const savedMessage = ref('')
const conflict = ref(false)
const latest = ref(null)
const confirmOpen = ref(false)
const confirmIssues = ref([])
const confirmError = ref('')
const rows = computed(() => sheet.value?.rows || [])
const readonly = computed(() => sheet.value?.status === 'CONFIRMED')
const classOptions = computed(() => {
  const groups = (course.value?.classes ?? []).map(group => ({ value: String(group.classId), label: group.className }))
  const current = String(route.params.classId)
  if (sheet.value && !groups.some(item => item.value === current)) groups.unshift({ value: current, label: sheet.value.className })
  return groups
})

// 分项权重与后端 GradeSheetService 保持一致，仅用于前端即时折算展示。
const parts = [
  { key: 'regular', label: '平时', weight: 30 },
  { key: 'attendance', label: '考勤', weight: 10 },
  { key: 'final', label: '期末', weight: 50 },
  { key: 'other', label: '其他', weight: 10 },
]
const zeroReasonOptions = [
  { value: '', label: '选择原因' },
  { value: 'ABSENT', label: '旷课' },
  { value: 'LEAVE', label: '缺勤' },
  { value: 'EARLY_LEAVE', label: '早退' },
  { value: 'OTHER', label: '其他原因' },
]
const zeroReasonLabels = { ABSENT: '旷课', LEAVE: '缺勤', EARLY_LEAVE: '早退', OTHER: '其他原因' }

const text = value => value === null || value === undefined ? '' : String(value)

function emptyEntry() {
  return { regular: '', attendance: '', final: '', other: '', manual: '', zeroReason: '' }
}

function entryOf(row) {
  return values.value[row.studentId] || emptyEntry()
}

function parseScore(raw) {
  const value = (raw ?? '').toString().trim()
  if (!value) return null
  if (!/^\d+$/.test(value) || Number(value) > 100) return undefined
  return Number(value)
}

function componentNumbers(entry) {
  return Object.fromEntries(parts.map(part => [part.key, parseScore(entry[part.key])]))
}

function hasComponents(entry) {
  return Object.values(componentNumbers(entry)).some(value => value !== null && value !== undefined)
}

function totalOf(entry) {
  const numbers = componentNumbers(entry)
  if (Object.values(numbers).some(value => value === undefined)) return undefined
  let weights = 0
  let sum = 0
  for (const part of parts) {
    const value = numbers[part.key]
    if (value !== null) {
      weights += part.weight
      sum += value * part.weight
    }
  }
  // 未录入任何分项时回落到直接录入的总成绩，兼容旧数据。
  return weights === 0 ? parseScore(entry.manual) : Math.round(sum / weights)
}

function scoreState(entry) {
  const total = totalOf(entry)
  return total === undefined ? 'invalid' : total === null ? 'empty' : 'entered'
}

const dirty = computed(() => rows.value.some(row => JSON.stringify(values.value[row.studentId]) !== baseline.value[row.studentId]))
const entered = computed(() => rows.value.filter(row => scoreState(entryOf(row)) === 'entered').length)
const unentered = computed(() => rows.value.filter(row => scoreState(entryOf(row)) === 'empty').length)
const invalid = computed(() => rows.value.length - entered.value - unentered.value)
const filters = computed(() => [['all', '全部', rows.value.length],
  ['empty', '未录入', unentered.value], ['entered', '已录入', entered.value], ['invalid', '待修正', invalid.value]])
const visible = computed(() => rows.value.filter(row => filter.value === 'all' || focusedStudent.value === row.studentId
  || scoreState(entryOf(row)) === filter.value))

const changedDraft = computed(() => new Map(rows.value
  .filter(row => JSON.stringify(values.value[row.studentId]) !== baseline.value[row.studentId])
  .map(row => [row.studentId, { ...values.value[row.studentId] }])))
const proposedDifferences = computed(() => (latest.value?.rows || [])
  .filter(row => changedDraft.value.has(row.studentId) && totalOf(changedDraft.value.get(row.studentId)) !== row.score))

function toEntry(row) {
  return {
    regular: text(row.regularScore),
    attendance: text(row.attendanceScore),
    final: text(row.finalScore),
    other: text(row.otherScore),
    manual: text(row.score),
    zeroReason: row.zeroReason ?? '',
  }
}

function loadSheet(next, edits = new Map()) {
  sheet.value = next
  const nextValues = {}
  for (const row of next.rows) {
    nextValues[row.studentId] = edits.has(row.studentId) ? { ...edits.get(row.studentId) } : toEntry(row)
  }
  values.value = nextValues
  baseline.value = Object.fromEntries(next.rows.map(row => [row.studentId, JSON.stringify(nextValues[row.studentId])]))
  conflict.value = false
  errorMessage.value = ''
}

function warnBeforeUnload(event) {
  if (!dirty.value) return
  event.preventDefault()
  event.returnValue = ''
}

// 切换班级、离开页面或关闭标签页前，避免误丢尚未暂存的分数。
onBeforeRouteLeave(() => !dirty.value || session.status !== 'authenticated'
  || window.confirm('当前成绩尚未保存，确定离开吗？'))
onMounted(() => window.addEventListener('beforeunload', warnBeforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnBeforeUnload))

watch(data, result => {
  if (result) {
    loadSheet(result)
    filter.value = 'all'
    savedMessage.value = ''
  }
})

async function focusGrade(studentId) {
  filter.value = 'all'
  await nextTick()
  document.getElementById(`grade-${studentId}`)?.focus()
}

function selectClass(classId) {
  router.push({ name: 'grades', params: { courseId: route.params.courseId, classId } })
}

async function handleWriteError(error, confirmation = false) {
  const failure = error.response?.data
  if (error.response?.status === 401) {
    session.clear('会话已过期，请重新登录。')
    await router.replace({ name: 'login' })
    return
  }
  if (['SHEET_VERSION_CONFLICT', 'SHEET_CONFIRMED'].includes(failure?.code)) {
    confirmOpen.value = false
    conflict.value = true
    errorMessage.value = failure.message
    return
  }
  if (confirmation) {
    confirmError.value = apiMessage(error, '暂时无法确认，请重试。')
    confirmIssues.value = ['SHEET_INCOMPLETE', 'SHEET_ZERO_REASON_MISSING'].includes(failure?.code) ? failure.details : []
    return
  }
  errorMessage.value = apiMessage(error, '暂时无法保存，请重试。')
  const studentId = failure?.details?.find(item => item.studentId)?.studentId
  if (studentId) await focusGrade(studentId)
}

async function save() {
  if (busy.value || readonly.value || conflict.value || !dirty.value) return
  errorMessage.value = ''
  savedMessage.value = ''
  const items = rows.value.map(row => {
    const entry = entryOf(row)
    const numbers = componentNumbers(entry)
    return {
      studentId: row.studentId,
      score: totalOf(entry),
      zeroReason: entry.zeroReason || null,
      regularScore: numbers.regular,
      attendanceScore: numbers.attendance,
      finalScore: numbers.final,
      otherScore: numbers.other,
    }
  })
  const invalidItem = items.find(item => item.score === undefined)
  if (invalidItem) {
    errorMessage.value = '各项成绩须为 0–100 的整数。'
    await focusGrade(invalidItem.studentId)
    return
  }
  busy.value = true
  try {
    const { data: response } = await api.put(sheetPath.value, { expectedVersion: sheet.value.version, items })
    const fresh = (await api.get(sheetPath.value)).data
    loadSheet(fresh)
    savedMessage.value = `已保存 ${response.saved} 条成绩，${response.empty} 人未录入。总成绩按 平时 30%、考勤 10%、期末 50%、其他 10% 折算。`
  } catch (error) {
    await handleWriteError(error)
  } finally {
    busy.value = false
  }
}

function askConfirm() {
  if (readonly.value || conflict.value) return
  if (dirty.value) {
    errorMessage.value = '有未保存的修改，请先阶段性保存。'
    return
  }
  confirmError.value = ''
  confirmIssues.value = []
  confirmOpen.value = true
}

async function confirmGrades() {
  if (busy.value || confirmIssues.value.length) return
  busy.value = true
  confirmError.value = ''
  savedMessage.value = ''
  try {
    const { data: response } = await api.post(`${sheetPath.value}/confirm`, { expectedVersion: sheet.value.version })
    loadSheet({ ...sheet.value, ...response })
    confirmOpen.value = false
    savedMessage.value = '本班成绩已确认并公布。'
  } catch (error) {
    await handleWriteError(error, true)
  } finally {
    busy.value = false
  }
}

async function showLatest() {
  busy.value = true
  try {
    latest.value = (await api.get(sheetPath.value)).data
  } catch (error) {
    await handleWriteError(error)
  } finally {
    busy.value = false
  }
}

function useLatest(keepEdits) {
  const edits = keepEdits ? changedDraft.value : new Map()
  loadSheet(latest.value, edits)
  latest.value = null
}

async function locateIssue(studentNo) {
  confirmOpen.value = false
  const row = rows.value.find(item => item.studentNo === studentNo)
  if (row) await focusGrade(row.studentId)
}

function issueLabel(reason) {
  return { NOT_ENTERED: '未录入', INVALID: '分项或总成绩无效', ZERO_REASON_MISSING: '0 分未选原因' }[reason] || reason
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy">
      <nav class="breadcrumbs" aria-label="页面路径">
        <RouterLink :to="{ name: 'grade-entry' }">成绩录入</RouterLink><i class="icon i-caret-right" aria-hidden="true"></i>
        <RouterLink :to="{ name: 'course', params: { courseId: route.params.courseId } }">{{ course?.name || '课程详情' }}</RouterLink><i class="icon i-caret-right" aria-hidden="true"></i>
        <span>{{ sheet?.className || '成绩册' }}</span>
      </nav>
      <h1>成绩录入</h1><p v-if="course">{{ course.code }} · {{ course.name }} · 平时 30%、考勤 10%、期末 50%、其他 10%</p>
    </div>
    <div v-if="status === 'ready' && rows.length && !readonly" class="page-actions">
      <button type="button" class="button button--soft" :disabled="busy || conflict || !dirty" @click="save">
        <i class="icon i-floppy-disk" aria-hidden="true"></i>{{ busy ? '保存中…' : '阶段性保存' }}
      </button>
      <button type="button" class="button button--dark" :disabled="busy || conflict" @click="askConfirm">
        <i class="icon i-check-circle" aria-hidden="true"></i>最终确认
      </button>
    </div>
  </div>
  <RequestState v-if="status !== 'ready'" :status="status" :message="loadMessage" @retry="reload" />
  <template v-else-if="sheet">
    <div class="grade-tools">
      <GlassSelect v-if="course?.classes.length" :model-value="String(route.params.classId)" :options="classOptions"
                   :disabled="busy" icon="i-users-three" size="sm" aria-label="成绩册班级"
                   @update:model-value="selectClass" />
      <strong v-else>{{ sheet.className }}</strong>
      <StatusBadge :label="readonly ? '已确认' : '草稿'" :tone="readonly ? 'green' : 'amber'" />
      <span class="version-tag">版本 v{{ sheet.version }}</span>
      <span v-if="dirty" class="unsaved"><i class="icon i-pencil-simple" aria-hidden="true"></i> 有未保存的修改</span>
    </div>
    <div v-if="conflict" class="inline-notice" role="alert">
      <i class="icon i-warning-circle" aria-hidden="true"></i>
      <span><strong>{{ errorMessage }}</strong><small>页面保留了你刚填的内容。</small></span>
      <button class="button button--soft" type="button" :disabled="busy" @click="showLatest">查看最新</button>
    </div>
    <p v-else-if="errorMessage" class="inline-notice" role="alert">{{ errorMessage }}</p>
    <p v-if="savedMessage" class="grade-save-status panel" role="status">{{ savedMessage }}</p>

    <section v-if="!rows.length" class="panel problem-panel">
      <span class="problem-icon"><i class="icon i-tray" aria-hidden="true"></i></span>
      <h2>该班还没有学生</h2><p>先去课程成员里加入学生。</p>
      <RouterLink class="button button--dark" :to="{ name: 'course', params: { courseId: route.params.courseId } }">去课程成员</RouterLink>
    </section>
    <div v-else class="detail-grid grades-grid">
      <section class="panel table-panel grade-panel">
        <div class="panel-heading section-heading">
          <div><h2>学生名单</h2><p>已录入 {{ entered }} 人 / 共 {{ rows.length }} 人</p></div>
          <div class="segmented" role="group" aria-label="录入状态筛选">
            <button v-for="[key, label, count] in filters" :key="key" type="button" :aria-pressed="filter === key" @click="filter = key">{{ label }} {{ count }}</button>
          </div>
        </div>
        <div v-if="visible.length" class="table-wrap">
          <table class="component-table">
            <caption class="sr-only">班级成绩录入（含平时、考勤、期末与其他成绩项）</caption>
            <thead>
              <tr>
                <th scope="col">学号</th><th scope="col">姓名</th>
                <th v-for="part in parts" :key="part.key" scope="col">{{ part.label }}<small>{{ part.weight }}%</small></th>
                <th scope="col">总成绩</th><th scope="col">录入状态</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in visible" :key="row.studentId" :class="{ 'invalid-row': scoreState(entryOf(row)) === 'invalid' }">
                <td class="mono">{{ row.studentNo }}</td><td><strong>{{ row.name }}</strong></td>
                <td v-for="part in parts" :key="part.key" class="component-cell">
                  <span v-if="readonly" class="mono">{{ row[`${part.key}Score`] ?? '—' }}</span>
                  <input v-else v-model="values[row.studentId][part.key]" class="score-input score-input--compact mono" type="text"
                         inputmode="numeric" maxlength="3" placeholder="—" :disabled="busy"
                         :id="part.key === 'regular' ? `grade-${row.studentId}` : undefined"
                         :aria-label="`${row.name}的${part.label}成绩`"
                         :aria-invalid="parseScore(values[row.studentId][part.key]) === undefined"
                         @focus="focusedStudent = row.studentId" @blur="focusedStudent = null">
                </td>
                <td class="component-cell total-cell">
                  <template v-if="readonly">
                    <strong class="readonly-score mono">{{ row.score ?? '未录入' }}</strong>
                  </template>
                  <template v-else>
                    <input v-if="!hasComponents(entryOf(row))" v-model="values[row.studentId].manual" class="score-input mono"
                           type="text" inputmode="numeric" maxlength="3" placeholder="未录入" :disabled="busy"
                           :aria-label="`${row.name}的总成绩`" :aria-invalid="parseScore(values[row.studentId].manual) === undefined">
                    <strong v-else class="computed-total mono">{{ totalOf(entryOf(row)) ?? '—' }}</strong>
                  </template>
                  <GlassSelect v-if="!readonly && totalOf(entryOf(row)) === 0" v-model="values[row.studentId].zeroReason"
                               :options="zeroReasonOptions" size="sm" aria-label="0 分原因" class="zero-reason" />
                  <small v-else-if="totalOf(entryOf(row)) === 0 && entryOf(row).zeroReason" class="danger-text">
                    {{ zeroReasonLabels[entryOf(row).zeroReason] }}
                  </small>
                </td>
                <td>
                  <StatusBadge v-if="readonly" label="已确认" tone="green" />
                  <StatusBadge v-else-if="scoreState(entryOf(row)) === 'invalid'" label="待修正" tone="red" />
                  <StatusBadge v-else-if="scoreState(entryOf(row)) === 'empty'" label="未录入" />
                  <StatusBadge v-else label="已录入" tone="green" />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else class="problem-panel"><p>没有符合条件的学生。</p><button type="button" class="button button--soft" @click="filter = 'all'">查看全部</button></div>
      </section>
      <aside class="grade-aside">
        <section class="olive-card sheet-hero">
          <header><span>本班录入进度</span><span class="hero-icon"><i class="icon" :class="readonly ? 'i-lock-key' : 'i-list-checks'" aria-hidden="true"></i></span></header>
          <div class="hero-value"><strong>{{ entered }}<span> / {{ rows.length }}</span></strong></div>
          <progress class="progress progress--light" :value="entered" :max="rows.length" aria-label="班级录入进度"></progress>
          <p>{{ readonly ? '本班成绩已确认并公布' : entered === rows.length ? '全部学生均已录入' : `还剩 ${rows.length - entered} 人待录入` }}</p>
        </section>
        <section class="panel grade-note">
          <i class="icon" :class="readonly ? 'i-lock-key' : 'i-info'" aria-hidden="true"></i>
          <div>
            <h2>{{ readonly ? '成绩已锁定' : '录入规则' }}</h2>
            <p>{{ readonly ? '该班成绩仅供查看。' : '分项留空表示未录入，总成绩按已录入分项权重折算；只填总成绩时按直接录入处理。0 分必须选择原因。' }}</p>
          </div>
        </section>
      </aside>
    </div>

    <ActionDialog v-if="confirmOpen" title="最终确认成绩" :description="`确认后，${sheet.className}的课程成绩将公布给学生，并转为只读。`"
                  :busy="busy" @close="confirmOpen = false">
      <p v-if="confirmError" class="form-alert" role="alert">{{ confirmError }}</p>
      <ul v-if="confirmIssues.length" class="dialog-list">
        <li v-for="issue in confirmIssues" :key="issue.studentNo">
          <button type="button" @click="locateIssue(issue.studentNo)">
            <strong>{{ issue.name }} · {{ issue.studentNo }}</strong><span>{{ issueLabel(issue.reason) }} · 定位</span>
          </button>
        </li>
      </ul>
      <template #footer="{ close }">
        <button type="button" class="button button--soft" :disabled="busy" @click="close">{{ confirmIssues.length ? '返回录入' : '取消' }}</button>
        <button v-if="!confirmIssues.length" type="button" class="button button--dark" :disabled="busy" @click="confirmGrades">确认并公布</button>
      </template>
    </ActionDialog>
    <ActionDialog v-if="latest" title="最新成绩册" :description="`服务器当前版本 v${latest.version}。`" @close="latest = null">
      <p v-if="latest.status === 'CONFIRMED'">本班成绩已公布，已确认的成绩可查看。</p>
      <ul v-else-if="proposedDifferences.length" class="dialog-list">
        <li v-for="row in proposedDifferences" :key="row.studentId"><strong>{{ row.name }}</strong><span>最新 {{ row.score ?? '未录入' }} · 你的输入 {{ totalOf(changedDraft.get(row.studentId)) ?? '未录入' }}</span></li>
      </ul>
      <template #footer="{ close }">
        <button type="button" class="button button--soft" @click="close">取消</button>
        <button type="button" class="button button--soft" @click="useLatest(false)">使用最新内容</button>
        <button v-if="latest.status !== 'CONFIRMED' && changedDraft.size" type="button" class="button button--dark" @click="useLatest(true)">保留修改，采用最新版本</button>
      </template>
    </ActionDialog>
  </template>
</template>

<style scoped>
.grade-save-status { margin-bottom: var(--gap); padding: 10px 14px; }
.component-table th small { display: block; color: var(--muted); font-weight: 500; font-size: 10px; }
.score-input--compact { width: 62px; min-height: 34px; padding: 4px 6px; text-align: center; }
.component-cell { padding-inline: 8px; }
.total-cell { min-width: 92px; }
.computed-total { font-size: 17px; }
.zero-reason { margin-top: 4px; min-width: 96px; }
</style>
