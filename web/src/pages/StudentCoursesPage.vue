<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { useUnsaved } from '../use-unsaved'
import { parts } from '../grade-policy'
import { useRoute } from 'vue-router'
import { api } from '../api'
import GlassSelect from '../components/GlassSelect.vue'
import RequestState from '../components/RequestState.vue'
import StatusBadge from '../components/StatusBadge.vue'
import TermSelect from '../components/TermSelect.vue'
import { useApiAction } from '../use-api-action'
import { useResource } from '../use-resource'
import { useSession } from '../session'

const route = useRoute()
const session = useSession()
const termId = ref(/^\d+$/.test(route.query.termId) ? route.query.termId : '')
// 选中课程只在页内切换，不再触发路由跳转；带 courseId 进入时作为初始选中项。
const activeCourseId = ref(route.params.courseId ? String(route.params.courseId) : '')
const { data, status, message, reload } = useResource(() => `/student/courses${termId.value ? `?termId=${termId.value}` : ''}`)
const { data: grade, status: gradeStatus, message: gradeMessage, reload: reloadGrade } = useResource(() => (
  activeCourseId.value ? `/student/courses/${activeCourseId.value}/grade` : null
))
const search = ref('')
const filter = ref('all')
const appealFilter = ref('all')
const appealReason = ref('')
const appealOpen = ref(false)
const appealNotice = ref('')
const { run: submitAppealRequest, pending: appealPending, message: appealError } = useApiAction()
const { data: appeals, status: appealStatus, reload: reloadAppeals } = useResource(() => '/student/appeals')
const { data: overview } = useResource(() => '/student/overview')
const filters = [['all', '全部课程'], ['published', '已公布'], ['unpublished', '未公布']]
const ticks = [0, 20, 40, 60, 80, 100]
const zeroReasonLabels = { ABSENT: '旷课', LEAVE: '缺勤', EARLY_LEAVE: '早退', OTHER: '其他原因' }
const appealLabels = { PENDING: '待处理', PROCESSING: '处理中', RESOLVED: '已核查', REJECTED: '维持原成绩' }
const appealTones = { PENDING: 'amber', PROCESSING: 'amber', RESOLVED: 'green', REJECTED: 'neutral' }
const appealFilterOptions = [
  { value: 'all', label: '全部状态' },
  { value: 'PENDING', label: '待处理' },
  { value: 'PROCESSING', label: '处理中' },
  { value: 'RESOLVED', label: '已核查' },
  { value: 'REJECTED', label: '维持原成绩' },
]
useUnsaved(computed(() => appealOpen.value && !!appealReason.value.trim()), appealPending, '异议尚未提交，确定离开吗？')
const courses = computed(() => data.value || [])
const published = computed(() => courses.value.filter(course => course.published).length)
const hasScore = course => course.published && Number.isInteger(course.score)

const visible = computed(() => {
  const query = search.value.trim().toLowerCase()
  return courses.value.filter(course => (filter.value === 'all' || course.published === (filter.value === 'published'))
    && `${course.name} ${course.code}`.toLowerCase().includes(query))
})
const plotted = computed(() => visible.value.filter(hasScore))
const isSelected = course => String(course.courseId) === activeCourseId.value

function scrollToDetails() {
  if (window.matchMedia('(max-width: 1000px)').matches) {
    nextTick(() => document.querySelector('.publication-panel')?.scrollIntoView({ block: 'start' }))
  }
}

function selectCourse(course) {
  if (isSelected(course)) { scrollToDetails(); return }
  if (appealPending.value) return
  if (appealOpen.value && appealReason.value.trim() && !window.confirm('异议尚未提交，确定切换课程吗？')) return
  activeCourseId.value = String(course.courseId)
  scrollToDetails()
  appealOpen.value = false
  appealReason.value = ''
  appealNotice.value = ''
}
const timeFormatter = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Shanghai' })

function confirmedTime(value) {
  if (!value) return ''
  // 数据库记录采用上海本地时区，已带偏移的时间保持原意。
  const input = value.replace(' ', 'T')
  const time = new Date(/(?:Z|[+-]\d{2}:?\d{2})$/.test(input) ? input : `${input}+08:00`)
  return Number.isNaN(time.getTime()) ? value : timeFormatter.format(time)
}

function clearFilters() {
  search.value = ''
  filter.value = 'all'
}

function makeupText(value) {
  if (!value) return ''
  return value.length > 16 ? value.slice(0, 16) : value
}

function componentText(course) {
  return [['平时', course.regularScore], ['考勤', course.attendanceScore], ['期末', course.finalScore], ['其他', course.otherScore]]
    .filter(([, value]) => value !== null && value !== undefined)
    .map(([label, value]) => `${label} ${value}`).join(' · ')
}

function explain(grade) {
  const used = parts.filter(p => Number.isInteger(grade[p.key + 'Score']))
  if (!used.length) return '教师直接录入总分，未提供分项。'
  const weight = used.reduce((sum, p) => sum + p.weight, 0)
  const terms = used.map(p => grade[p.key + 'Score'] + ' × ' + p.weight).join(' + ')
  return '（' + terms + '）÷ ' + weight + ' ≈ ' + grade.score + ' 分。按已录入分项的权重折算并四舍五入。'
}
watch(termId, () => {
  activeCourseId.value = ''
  appealOpen.value = false
  appealReason.value = ''
  appealNotice.value = ''
  clearFilters()
})
const appealList = computed(() => appeals.value || [])
const selectedAppeal = computed(() => activeCourseId.value
  ? appealList.value.find(item => String(item.courseId) === activeCourseId.value) || null
  : null)
const visibleAppeals = computed(() => appealList.value.filter(item =>
  (!termId.value || courses.value.some(c => c.courseId === item.courseId))
  && (appealFilter.value === 'all' || item.status === appealFilter.value)))

watch(() => route.params.courseId, value => {
  if (value) activeCourseId.value = String(value)
  appealOpen.value = false
  appealReason.value = ''
  appealNotice.value = ''
})

async function submitAppeal() {
  appealNotice.value = ''
  const reason = appealReason.value.trim()
  if (reason.length < 5) {
    appealNotice.value = '请至少填写 5 个字符，说明具体问题。'
    return
  }
  const response = await submitAppealRequest(() => api.post('/student/appeals', {
    courseId: Number(activeCourseId.value), reason,
  }))
  if (!response) return
  appealOpen.value = false
  appealReason.value = ''
  appealNotice.value = '异议已提交，处理结果会显示在本页与通知中心。'
  reloadAppeals()
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy">
      <div class="student-head">
        <span class="student-avatar" aria-hidden="true">{{ (session.user.displayName || '学').slice(0, 1) }}</span>
        <div class="student-head-copy">
          <h1 class="student-name">{{ session.user.displayName }}</h1>
          <p class="student-meta">
            <span>课程与成绩</span><i aria-hidden="true">·</i>
            <span>{{ overview?.className || '待分班' }}</span><i aria-hidden="true">·</i>
            <span class="mono">{{ overview?.studentNo || session.user.username }}</span>
          </p>
        </div>
      </div>
    </div>
    <div class="page-actions"><TermSelect v-model="termId" :disabled="appealPending || (appealOpen && !!appealReason.trim())" /><label v-if="courses.length" class="search-field student-search">
      <i class="icon i-magnifying-glass" aria-hidden="true"></i>
      <input v-model="search" type="search" placeholder="课程名称或代码" aria-label="搜索课程名称或代码">
    </label></div>
  </div>
  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <section v-else-if="!courses.length" class="panel problem-panel">
    <span class="problem-icon"><i class="icon i-tray" aria-hidden="true"></i></span>
    <h2>{{ termId ? '本学期没有课程' : '暂未加入课程' }}</h2><p>{{ termId ? '请尝试其他学期。' : '请联系任课教师核对课程名单。' }}</p>
    <button v-if="termId" class="button button--soft" @click="termId = ''">查看全部学期</button>
  </section>
  <template v-else>
    <div class="segmented" role="group" aria-label="成绩公布状态">
      <button v-for="[key, label] in filters" :key="key" type="button" :aria-pressed="filter === key" @click="filter = key">{{ label }}</button>
    </div>
    <div class="student-grid">
      <section class="panel student-chart" aria-labelledby="chart-title">
        <div class="panel-heading chart-heading">
          <h2 id="chart-title">课程成绩</h2>
          <span v-if="plotted.length" class="chart-key"><i aria-hidden="true"></i>及格线 60 分<span class="chart-hint">点击课程查看构成</span></span>
        </div>
        <div v-if="plotted.length" class="score-chart score-chart--animate">
          <div class="chart-axis" aria-hidden="true">
            <span>课程</span><div class="chart-scale"><span v-for="tick in ticks" :key="tick" :style="{ '--tick': `${tick}%` }">{{ tick }}</span></div><span>分数</span>
          </div>
          <ul class="chart-list">
            <li v-for="course in plotted" :key="course.courseId">
              <div class="chart-row" role="button" tabindex="0"
                   :class="{ 'chart-row--low': course.score < 60 }"
                   :aria-current="isSelected(course) ? 'true' : undefined" :aria-label="`查看${course.name}的成绩构成`"
                   @click="selectCourse(course)"
                   @keydown.enter.prevent="selectCourse(course)"
                   @keydown.space.prevent="selectCourse(course)">
                <span class="chart-course" :title="course.name">{{ course.name }}</span>
                <span class="chart-track" aria-hidden="true" :style="{ '--score': `${course.score}%` }">
                  <span class="chart-bar"><span class="chart-marker"></span></span>
                </span>
                <strong class="chart-score mono" aria-hidden="true">{{ course.score }}</strong>
              </div>
            </li>
          </ul>
        </div>
        <div v-else class="chart-empty">
          <span class="panel-icon"><i class="icon i-clock" aria-hidden="true"></i></span><p>当前范围暂无已公布成绩</p>
        </div>
      </section>
      <aside class="panel publication-panel">
        <h2>公布情况</h2>
        <div class="publication-total mono"><strong>{{ published }}</strong><span> / {{ courses.length }} 门已公布</span></div>
        <progress class="progress progress--olive" :value="published" :max="courses.length" aria-label="课程公布进度"></progress>
        <dl class="publication-stats">
          <div><dt>未公布</dt><dd>{{ courses.length - published }}</dd></div>
          <div><dt>已公布中未及格</dt><dd>{{ courses.filter(course => hasScore(course) && course.score < 60).length }}</dd></div>
        </dl>
        <template v-if="activeCourseId">
          <div v-if="gradeStatus === 'ready'" class="selected-grade">
            <div class="selected-head">
              <div class="selected-title">
                <strong>{{ grade.name }}</strong>
                <small>{{ grade.termName }} · {{ grade.credits }} 学分 · {{ grade.category === 'ELECTIVE' ? '选修' : '必修' }}</small>
              </div>
              <div v-if="hasScore(grade)" class="selected-total">
                <strong class="mono">{{ grade.score }}</strong><span>分</span>
              </div>
              <StatusBadge v-else :label="grade.published ? '已公布' : '未公布'" :tone="grade.published ? 'green' : 'neutral'" />
            </div>
            <dl v-if="hasScore(grade)" class="selected-parts">
              <div><dt>平时</dt><dd class="mono">{{ grade.regularScore ?? '—' }}</dd></div>
              <div><dt>考勤</dt><dd class="mono">{{ grade.attendanceScore ?? '—' }}</dd></div>
              <div><dt>期末</dt><dd class="mono">{{ grade.finalScore ?? '—' }}</dd></div>
              <div><dt>其他</dt><dd class="mono">{{ grade.otherScore ?? '—' }}</dd></div>
              <div><dt>绩点</dt><dd class="mono">{{ grade.gradePoint ?? '—' }}</dd></div>
            </dl>
            <details class="score-explain" v-if="hasScore(grade)">
              <summary>查看总分怎么算</summary>
              <p>{{ explain(grade) }}</p>
              <p>平时 30% · 考勤 10% · 期末 50% · 其他 10%。未录入的分项不计权重。</p>
            </details>
            <div class="selected-meta">
              <small v-if="grade.confirmedAt">公布于 {{ confirmedTime(grade.confirmedAt) }}</small>
              <small v-if="grade.score === 0 && grade.zeroReason" class="danger-text">0 分原因：{{ zeroReasonLabels[grade.zeroReason] }}</small>
              <small v-if="grade.makeupAt" class="danger-text">补考时间：{{ makeupText(grade.makeupAt) }}</small>
            </div>
          </div>
          <div v-else-if="gradeStatus !== 'idle'" class="student-grade-request">
            <p v-if="gradeStatus === 'loading'" class="muted" role="status">正在查询本人成绩…</p>
            <p v-else class="form-alert" role="alert">{{ gradeMessage }}</p>
            <button v-if="gradeStatus === 'error'" class="button button--soft" type="button" @click="reloadGrade">重试</button>
          </div>
          <div v-if="gradeStatus === 'ready' && grade.published && Number.isInteger(grade.score)" class="appeal-card">
            <p v-if="appealStatus === 'loading'" role="status">正在读取工单…</p>
            <button v-else-if="appealStatus !== 'ready'" class="button button--soft" @click="reloadAppeals">重试读取异议</button>
            <template v-else-if="selectedAppeal && !appealOpen">
              <div class="appeal-head">
                <strong>成绩异议</strong>
                <StatusBadge :label="appealLabels[selectedAppeal.status]" :tone="appealTones[selectedAppeal.status]" />
              </div>
              <p class="appeal-text">{{ selectedAppeal.reason }}</p>
              <p v-if="selectedAppeal.reply" class="appeal-reply"><strong>教师回复</strong>{{ selectedAppeal.reply }}</p>
              <small class="muted">工单 #{{ selectedAppeal.id }} · 提交于 {{ selectedAppeal.createdAt }}</small>
              <p v-if="selectedAppeal.handledAt" class="muted">反馈于 {{ selectedAppeal.handledAt }}</p>
              <template v-if="['RESOLVED', 'REJECTED'].includes(selectedAppeal.status)">
                <p>工单已结案，原公布成绩仍有效。需要更正请按学校流程办理。</p>
                <button class="button button--text" type="button" @click="appealOpen = true">有新依据，重新提交</button>
              </template>
            </template>
            <button v-else-if="!appealOpen" type="button" class="button button--soft" @click="appealOpen = true">
              <i class="icon i-note-pencil" aria-hidden="true"></i>成绩有异议
            </button>
            <form v-else class="appeal-form" @submit.prevent="submitAppeal">
              <label :for="`appeal-${grade.courseId}`">异议说明</label>
              <small class="muted">请写明需要核对的分项和依据。{{ appealReason.trim().length }} / 500 字，至少 5 字。</small>
              <textarea :disabled="appealPending" :id="`appeal-${grade.courseId}`" v-model="appealReason" rows="4" maxlength="500" required
                        placeholder="例如：平时分与卷面分合计有误，请老师核对"></textarea>
              <p v-if="appealError" class="form-alert" role="alert">{{ appealError }}</p>
              <div class="appeal-actions">
                <button type="button" class="button button--text" :disabled="appealPending" @click="appealOpen = false; appealReason = ''">取消</button>
                <button type="submit" class="button button--dark" :disabled="appealPending || appealReason.trim().length < 5">
                  {{ appealPending ? '提交中…' : '提交异议' }}
                </button>
              </div>
            </form>
            <p v-if="appealNotice" class="notice" role="status">{{ appealNotice }}</p>
          </div>
        </template>
      </aside>
    </div>
    <section class="panel table-panel student-records">
      <div class="panel-heading section-heading"><h2>课程明细</h2><span class="muted">{{ visible.length }} 门课程</span></div>
      <div v-if="visible.length" class="table-wrap">
        <table>
          <caption class="sr-only">课程成绩明细</caption>
          <thead><tr><th scope="col">课程</th><th scope="col">学期 / 学分</th><th scope="col">公布状态</th><th scope="col">成绩 / 绩点</th></tr></thead>
          <tbody>
            <tr v-for="course in visible" :key="course.courseId" :class="{ 'selected-record': isSelected(course), 'clickable-row': true }"
                @click="selectCourse(course)">
              <td><div class="student-record-name">
                <button type="button" class="link-button" :aria-label="`查看${course.name}的成绩构成`"
                        @click.stop="selectCourse(course)">{{ course.name }}</button>
                <small>{{ course.code }}<span class="student-teacher-inline"> · {{ course.teacherName }}</span></small>
              </div></td>
              <td><div class="student-record-name"><span>{{ course.termName }}</span><small>{{ course.credits }} 学分 · {{ course.category === 'ELECTIVE' ? '选修' : '必修' }} · {{ course.teacherName }}</small></div></td>
              <td><StatusBadge :label="course.published ? '已公布' : '未公布'" :tone="course.published ? 'green' : 'neutral'" /></td>
              <td>
                <span v-if="hasScore(course)" class="record-score" :class="{ 'record-score--low': course.score < 60 }">
                  <strong class="mono">{{ course.score }}</strong>
                  <span class="record-detail">
                    <small>绩点 {{ course.gradePoint }} · {{ course.creditEarned ? `获得 ${course.credits} 学分` : '未获学分' }}</small>
                    <small v-if="componentText(course)">{{ componentText(course) }}</small>
                    <small v-if="course.score === 0 && course.zeroReason" class="danger-text">0 分原因：{{ zeroReasonLabels[course.zeroReason] }}</small>
                  </span>
                </span>
                <span v-else class="muted" aria-label="暂无可显示成绩">—</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else class="problem-panel">
        <p>没有匹配的课程。</p>
        <button class="button button--soft" type="button" @click="clearFilters">清除筛选</button>
      </div>
    </section>
  <section v-if="appealList.length" class="panel table-panel appeal-records">
    <div class="panel-heading section-heading">
      <div><h2>成绩异议记录</h2><p>提交后可在这里查看处理状态与教师反馈</p></div>
      <GlassSelect v-model="appealFilter" :options="appealFilterOptions" size="sm" aria-label="按异议状态筛选" />
    </div>
    <div v-if="visibleAppeals.length" class="table-wrap">
      <table>
        <caption class="sr-only">成绩异议记录</caption>
        <thead><tr><th scope="col">课程</th><th scope="col">提交内容</th><th scope="col">状态</th><th scope="col">教师回复</th><th scope="col">提交时间</th></tr></thead>
        <tbody>
          <tr v-for="item in visibleAppeals" :key="item.id">
            <td><div class="student-record-name"><strong>{{ item.courseName }}</strong><small>{{ item.courseCode }} · {{ item.termName }}</small></div></td>
            <td class="appeal-cell">{{ item.reason }}</td>
            <td><StatusBadge :label="appealLabels[item.status]" :tone="appealTones[item.status]" /></td>
            <td class="appeal-cell">{{ item.reply || '—' }}</td>
            <td class="mono muted">{{ item.createdAt }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else class="appeal-empty muted">当前筛选下没有异议记录。</p>
  </section>
  </template>
</template>

<style scoped>
.publication-panel { scroll-margin-top: 74px; }
.selected-parts > div { min-width: 0; }
.selected-grade { display: block; }
.selected-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; }
.selected-title { display: grid; gap: 2px; min-width: 0; }
.selected-title strong { font-size: 14px; }
.selected-title small { color: var(--muted); font-size: 11px; overflow-wrap: anywhere; }
.selected-total { display: flex; align-items: baseline; gap: 2px; flex: none; }
.selected-total strong { font-size: 26px; line-height: 1; }
.selected-total span { font-size: 11px; color: var(--muted); }
.selected-parts { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 6px; margin: 10px 0 8px; padding: 9px 0; border-top: 1px dashed var(--line); border-bottom: 1px dashed var(--line); }
.selected-parts > div { display: grid; gap: 1px; text-align: center; }
.selected-parts dt { color: var(--muted); font-size: 10px; }
.selected-parts dd { margin: 0; font-size: 15px; font-weight: 650; }
.selected-meta { display: grid; gap: 2px; }
.selected-meta small { color: var(--muted); font-size: 11px; }
.chart-row { cursor: pointer; }
.link-button { padding: 0; border: 0; background: none; color: var(--ink); font: inherit; font-weight: 600; text-align: left; cursor: pointer; }
.link-button:hover { text-decoration: underline; }
.clickable-row { cursor: pointer; }
.chart-hint { margin-left: 12px; color: var(--muted); }
.record-score { align-items: center; }
.record-detail { display: grid; gap: 1px; text-align: left; }
.record-detail small { color: var(--muted); font-size: 11px; line-height: 1.5; }
.student-head { display: flex; align-items: center; gap: 12px; }
.student-avatar { display: grid; place-items: center; width: 44px; height: 44px; border-radius: 50%; background: linear-gradient(145deg, #2a5450, #1b3f42); color: #f4fbf5; font-size: 18px; font-weight: 600; box-shadow: 0 4px 12px #1c465026; }
.student-name { font-size: 24px; line-height: 1.15; letter-spacing: -.012em; }
.student-meta { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 3px; color: var(--muted); font-size: 12.5px; }
.student-meta i { font-style: normal; opacity: .45; }
.student-meta .mono { color: var(--ink); }
.appeal-card { margin-top: 12px; padding-top: 12px; border-top: 1px solid var(--line); display: grid; gap: 8px; }
.appeal-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.appeal-text { font-size: 13px; overflow-wrap: anywhere; }
.appeal-reply { display: grid; gap: 2px; padding: 8px 10px; border-radius: 10px; background: var(--glass-control, #f4f6f1); font-size: 12px; }
.appeal-form { display: grid; gap: 7px; }
.appeal-form label { font-size: 12px; color: var(--muted); }
.appeal-form textarea { width: 100%; padding: 9px 10px; border: 1px solid var(--glass-edge, var(--line)); border-radius: 10px; background: var(--glass-control, #fff); font: inherit; color: var(--ink); resize: vertical; }
.appeal-actions { display: flex; justify-content: flex-end; gap: 6px; }
.appeal-cell { white-space: normal; min-width: 160px; }
.appeal-empty { padding: 16px 18px; }
.appeal-records { margin-top: var(--gap); }
</style>
