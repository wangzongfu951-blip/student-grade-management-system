<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import GradePaste from '../components/GradePaste.vue'
import { useUnsaved } from '../use-unsaved'
import { parts, parseScore, hasComponents, totalOf, toEntry, patchFor, sameEntry, reconcile, inspectSheet } from '../grade-policy'
import { useRoute, useRouter } from 'vue-router'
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
function undoEdits() {
  if (!busy.value && window.confirm('放弃未暂存的修改，恢复到上次读取或保存的成绩吗？')) {
    loadSheet(sheet.value)
    savedMessage.value = '已恢复到本页上次保存或读取的版本。'
  }
}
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

const zeroReasonOptions = [
  { value: '', label: '选择原因' },
  { value: 'ABSENT', label: '旷课' },
  { value: 'LEAVE', label: '缺勤' },
  { value: 'EARLY_LEAVE', label: '早退' },
  { value: 'OTHER', label: '其他原因' },
]
const zeroReasonLabels = { ABSENT: '旷课', LEAVE: '缺勤', EARLY_LEAVE: '早退', OTHER: '其他原因' }


function emptyEntry() {
  return { regular: '', attendance: '', final: '', other: '', manual: '', zeroReason: '' }
}

function entryOf(row) {
  return values.value[row.studentId] || emptyEntry()
}

function scoreState(entry) {
  const total = totalOf(entry)
  return total === undefined ? 'invalid' : total === null ? 'empty' : 'entered'
}

const search = ref('')
const pasteOpen = ref(false)
const reviewPartial = ref(false)
const report = computed(() => inspectSheet(rows.value, values.value))
const entered = computed(() => rows.value.length - report.value.invalid - report.value.empty)
const unentered = computed(() => report.value.empty)
const filters = computed(() => [['all', '全部', rows.value.length],
  ['empty', '未录入', unentered.value], ['entered', '已录入', entered.value], ['invalid', '待修正', report.value.invalid]])
const visible = computed(() => rows.value.filter(row => {
  const query = search.value.trim().toLowerCase()
  return (row.name + ' ' + row.studentNo).toLowerCase().includes(query)
    && (filter.value === 'all' || focusedStudent.value === row.studentId || scoreState(entryOf(row)) === filter.value)
}))

const changedDraft = computed(() => new Map(rows.value
  .filter(row => !sameEntry(values.value[row.studentId], baseline.value[row.studentId]))
  .map(row => [row.studentId, { ...values.value[row.studentId] }])))
const dirty = computed(() => changedDraft.value.size > 0 || pasteOpen.value)
const proposedDifferences = computed(() => (latest.value?.rows || [])
  .filter(row => changedDraft.value.has(row.studentId) && !sameEntry(changedDraft.value.get(row.studentId), toEntry(row))))
const removed = computed(() => rows.value.filter(row => changedDraft.value.has(row.studentId)
  && !latest.value?.rows.some(fresh => fresh.studentId === row.studentId)))
const useRemote = ref([])
function describe(entry) {
  const fields = parts.filter(p => entry[p.key] !== '').map(p => p.label + ' ' + entry[p.key])
  return [...fields, '总分 ' + (totalOf(entry) ?? '未录入'), zeroReasonLabels[entry.zeroReason]].filter(Boolean).join(' · ')
}

function loadSheet(next, edits) {
  const state = reconcile(next.rows, edits)
  baseline.value = state.baseline
  values.value = state.values
  sheet.value = next
  conflict.value = false
  errorMessage.value = ''
  focusedStudent.value = null
}

function applyPaste(changes) {
  for (const row of changes) values.value[row.studentId] = row.next
  pasteOpen.value = false
  filter.value = 'all'
  search.value = ''
  savedMessage.value = '已填入 ' + changes.length + ' 人，请核对后阶段性保存。'
}

function onEdit(entry, component) {
  if (component && hasComponents(entry)) entry.manual = ''
  if (totalOf(entry) !== 0) entry.zeroReason = ''
  savedMessage.value = ''
}

function moveDown(event) {
  const field = event.target.dataset.field
  const inputs = [...event.target.closest('tbody').querySelectorAll('input[data-field="' + field + '"]')]
  const next = inputs[inputs.indexOf(event.target) + (event.shiftKey ? -1 : 1)]
  if (next) { next.focus(); next.select() }
}

useUnsaved(dirty, busy, '成绩尚未保存，离开将丢失当前修改。确定离开吗？')

watch(data, result => {
  if (result) {
    loadSheet(result)
    filter.value = 'all'
    const target = result.rows.find(row => String(row.studentId) === route.query.focus)
    search.value = target?.studentNo || ''
    savedMessage.value = ''
  }
})

async function focusGrade(studentId) {
  search.value = ''
  filter.value = 'all'
  await nextTick()
  const tr = document.getElementById('grade-' + studentId)?.closest('tr')
  const target = tr?.querySelector('[aria-invalid="true"], .zero-reason button') || tr?.querySelector('input')
  target?.focus()
  tr?.scrollIntoView({ block: 'center' })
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
  const items = Array.from(changedDraft.value, ([studentId, entry]) => patchFor(studentId, entry))
  const invalidItem = items.find(item => item.score === undefined)
  if (invalidItem) {
    errorMessage.value = '各项成绩须为 0–100 的整数。'
    await focusGrade(invalidItem.studentId)
    return
  }
  busy.value = true
  try {
    const { data: response } = await api.put(sheetPath.value, { expectedVersion: sheet.value.version, items })
    // 只合并本次已提交的行。后续其他窗口保存时，仍按返回的版本检查冲突。
    const saved = new Map(items.map(item => [item.studentId, item]))
    loadSheet({ ...sheet.value, version: response.version,
      rows: rows.value.map(row => ({ ...row, ...saved.get(row.studentId) })) })
    savedMessage.value = '已暂存 ' + items.length + ' 人 · 全班尚有 ' + unentered.value + ' 人未录入。学生暂不可见。'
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
  confirmIssues.value = report.value.issues
  reviewPartial.value = false
  confirmOpen.value = true
}

async function confirmGrades() {
  if (busy.value || dirty.value || confirmIssues.value.length || (report.value.partial.length && !reviewPartial.value)) return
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
    useRemote.value = []
    latest.value = (await api.get(sheetPath.value)).data
  } catch (error) {
    await handleWriteError(error)
  } finally {
    busy.value = false
  }
}

function useLatest(keepEdits) {
  const edits = keepEdits ? new Map(changedDraft.value) : new Map()
  for (const id of useRemote.value) edits.delete(id)
  loadSheet(latest.value, edits)
  latest.value = null
  filter.value = 'all'
  search.value = ''
  savedMessage.value = dirty.value ? '已合并。请核对 ' + changedDraft.value.size + ' 人的修改并重新暂存。' : '当前内容已与服务器一致。'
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
      <button type="button" class="button button--soft" :disabled="busy || conflict" @click="pasteOpen = true">粘贴成绩</button>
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
      <span v-if="dirty" class="unsaved"><i class="icon i-pencil-simple" aria-hidden="true"></i> {{ changedDraft.size }} 人待保存</span>
      <button v-if="dirty && !readonly && !conflict" type="button" class="button button--text" :disabled="busy" @click="undoEdits">撤销未保存修改</button>
    </div>
    <div v-if="!readonly && rows.length" class="panel preflight">
      <div><strong>公布前检查</strong><small>按全班检查，筛选不影响结果。按 Enter 向下录入，Shift + Enter 返回。</small></div>
      <button v-if="report.issues.length" type="button" class="button button--soft danger-text" @click="focusGrade(report.issues[0].studentId)">
        {{ report.issues.length }} 人需处理 · 定位首项
      </button>
      <span v-else>{{ dirty ? '校验通过，待暂存' : '全班已填齐' }}</span>
      <span>{{ report.partial.length }} 人分项未填全 · {{ report.failed }} 人不及格</span>
    </div>
    <GradePaste v-if="pasteOpen" :rows="rows" :values="values" @apply="applyPaste" @close="pasteOpen = false" />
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
          <input class="roster-query" type="search" v-model="search" placeholder="查姓名或学号" aria-label="查姓名或学号">
          <button v-if="search" type="button" class="button button--text" @click="search = ''; filter = 'all'">显示全班</button>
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
              <tr v-for="row in visible" :key="row.studentId" :class="{ 'invalid-row': scoreState(entryOf(row)) === 'invalid', 'edited-row': changedDraft.has(row.studentId) }">
                <td class="mono">{{ row.studentNo }}</td><td><strong>{{ row.name }}</strong></td>
                <td v-for="part in parts" :key="part.key" class="component-cell">
                  <span v-if="readonly" class="mono">{{ row[`${part.key}Score`] ?? '—' }}</span>
                  <input v-else v-model="values[row.studentId][part.key]" class="score-input score-input--compact mono" type="text"
                         inputmode="numeric" maxlength="3" placeholder="—" :disabled="busy"
                         :data-field="part.key" @input="onEdit(entryOf(row), true)" @keydown.enter.prevent="moveDown"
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
                           data-field="manual" @input="onEdit(entryOf(row), false)" @keydown.enter.prevent="moveDown"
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
                  <StatusBadge v-else-if="totalOf(entryOf(row)) === 0 && !entryOf(row).zeroReason" label="缺零分原因" tone="amber" />
                  <StatusBadge v-else-if="scoreState(entryOf(row)) === 'empty'" label="未录入" />
                  <StatusBadge v-else label="已录入" tone="green" />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else class="problem-panel"><p>没有符合条件的学生。</p><button type="button" class="button button--soft" @click="filter = 'all'; search = ''">查看全部</button></div>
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
      <p>全班 {{ rows.length }} 人 · 已录入 {{ entered }} 人 · 不及格 {{ report.failed }} 人（含零分 {{ report.zero }} 人）。公布后将向不及格学生发送通知。</p>
      <p v-if="confirmIssues.length" class="danger-text">请先处理以下 {{ confirmIssues.length }} 项再公布。</p>
      <template v-else-if="report.partial.length">
        <p>以下 {{ report.partial.length }} 人按已录入分项重新折算，请确认没有漏录。</p>
        <ul class="dialog-list">
          <li v-for="item in report.partial" :key="item.studentId">
            <button type="button" @click="locateIssue(item.studentNo)">
              <strong>{{ item.name }} · {{ item.studentNo }}</strong><span>缺 {{ item.missing }} · 折算 {{ item.score }} 分</span>
            </button>
          </li>
        </ul>
        <label><input type="checkbox" v-model="reviewPartial"> 已核对，按当前分项折算公布</label>
      </template>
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
        <button v-if="!confirmIssues.length" type="button" class="button button--dark" :disabled="busy || (report.partial.length > 0 && !reviewPartial)" @click="confirmGrades">确认并公布</button>
      </template>
    </ActionDialog>
    <ActionDialog v-if="latest" title="最新成绩册" :description="`服务器当前版本 v${latest.version}。`" @close="latest = null">
      <p v-if="latest.status === 'CONFIRMED'">本班成绩已公布，已确认的成绩可查看。</p>
      <template v-else>
        <p v-if="removed.length" role="alert">名单已变化，以下修改无法合并，请先记录内容。</p>
        <p v-for="row in removed" :key="row.studentId">{{ row.name }} · {{ describe(changedDraft.get(row.studentId)) }}</p>
        <p v-if="proposedDifferences.length">逐人核对分项与零分原因。合并时默认保留本页该生整行，勾选可改用服务器整行。</p>
        <ul class="dialog-list">
          <li v-for="row in proposedDifferences" :key="row.studentId" class="diff-row">
            <strong>{{ row.name }} · {{ row.studentNo }}</strong>
            <span>最新 · {{ describe(toEntry(row)) }}</span>
            <span>本页 · {{ describe(changedDraft.get(row.studentId)) }}</span>
            <label><input v-model="useRemote" type="checkbox" :value="row.studentId"> 采用该生最新内容</label>
          </li>
        </ul>
      </template>
      <template #footer="{ close }">
        <button type="button" class="button button--soft" @click="close">取消</button>
        <button type="button" class="button button--soft" @click="useLatest(false)">放弃本页修改，使用最新</button>
        <button v-if="latest.status !== 'CONFIRMED' && changedDraft.size && !removed.length" type="button" class="button button--dark" @click="useLatest(true)">合并到最新版本</button>
      </template>
    </ActionDialog>
  </template>
</template>

<style scoped>
.preflight { display: flex; flex-wrap: wrap; align-items: center; gap: 10px 18px; margin-bottom: var(--gap); padding: 14px 18px; }
.preflight > div { flex: 1 1 250px; }
.preflight small, .diff-row span { display: block; color: var(--muted); }
.dialog-list li.diff-row { display: grid; gap: 5px; }
.roster-query { border: 1px solid var(--line); border-radius: 10px; padding: 8px 11px; width: min(100%, 200px); background: #ffffffc9; }
.grade-panel .section-heading, .grade-panel .segmented { flex-wrap: wrap; }
.edited-row td:first-child { box-shadow: inset 3px 0 var(--olive); }
.grade-panel .table-wrap { max-height: 65vh; scroll-padding-top: 65px; }
.grade-panel thead th { position: sticky; top: 0; background: #f1f5ed; z-index: 1; }
@media (max-width: 720px) {
  .grade-panel .component-table th { width: auto; }
  .grade-panel .component-table :is(th,td):nth-child(2) { position: sticky; left: 0; background: #f1f5ed; min-width: 78px; max-width: 112px; }
  .grade-panel .component-table th:nth-child(2) { z-index: 2; }
  .score-input { font-size: 16px; }
}
.grade-save-status { margin-bottom: var(--gap); padding: 10px 14px; }
.component-table th small { display: block; color: var(--muted); font-weight: 500; font-size: 10px; }
.score-input--compact { width: 62px; min-height: 34px; padding: 4px 6px; text-align: center; }
.component-cell { padding-inline: 8px; }
.total-cell { min-width: 92px; }
.computed-total { font-size: 17px; }
.zero-reason { margin-top: 4px; min-width: 96px; }
</style>
