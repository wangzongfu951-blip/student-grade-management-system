<script setup>
import TermProjection from '../components/TermProjection.vue'
import { computed, ref, watch } from 'vue'
import RequestState from '../components/RequestState.vue'
import ScoreDistributionChart from '../components/ScoreDistributionChart.vue'
import StatusBadge from '../components/StatusBadge.vue'
import TermSelect from '../components/TermSelect.vue'
import { downloadCsv } from '../download'
import { useResource } from '../use-resource'
import { useSession } from '../session'

const session = useSession()
const termId = ref('')
const query = computed(() => termId.value ? `?termId=${termId.value}` : '')
const { data, status, message, reload } = useResource(() => `/student/courses${query.value}`)
const overviewResource = useResource(() => `/student/overview${query.value}`)
const overview = computed(() => overviewResource.data.value)
const exporting = ref(false)
const notice = ref('')
watch(termId, () => { notice.value = '' })
const courses = computed(() => data.value || [])
const published = computed(() => courses.value.filter(item => item.published && Number.isInteger(item.score)))
const pending = computed(() => courses.value.filter(item => !item.published))
const average = computed(() => overview.value?.average ?? null)
const passCount = computed(() => published.value.filter(item => item.score >= 60).length)
const passRate = computed(() => published.value.length ? Math.round(passCount.value / published.value.length * 100) : null)
const best = computed(() => published.value.length ? published.value.reduce((a, b) => a.score >= b.score ? a : b) : null)
const focus = computed(() => published.value.length ? published.value.reduce((a, b) => a.score <= b.score ? a : b) : null)
const distribution = computed(() => {
  const counts = [0, 0, 0, 0, 0]
  published.value.forEach(item => { counts[item.score < 60 ? 0 : item.score >= 90 ? 4 : Math.floor((item.score - 60) / 10) + 1]++ })
  return ['60 分以下', '60–69', '70–79', '80–89', '90–100'].map((label, index) => ({ label, count: counts[index] }))
})
const metrics = computed(() => [
  ['修读课程', courses.value.length, '门'], ['已获 / 应修学分', `${overview.value?.earnedCredits ?? 0} / ${overview.value?.registeredCredits ?? 0}`, ''],
  ['加权平均分', average.value ?? '—', average.value == null ? '' : '分'], ['平均绩点（5 分制）', overview.value?.gpa ?? '—', ''],
])
const insight = computed(() => {
  if (!published.value.length) return { title: '等待成绩公布', text: '当前还没有可分析的成绩，公布后这里会生成个人学习概况。' }
  if (focus.value.score < 60) return { title: `优先巩固《${focus.value.name}》`, text: `该课程当前为 ${focus.value.score} 分，建议先核对知识薄弱环节；其他已公布课程保持正常复习节奏。` }
  if (best.value.score >= 90) return { title: `保持《${best.value.name}》的优势`, text: `该课程取得 ${best.value.score} 分。当前已公布成绩全部及格，可继续关注待公布课程。` }
  if (average.value == null) return { title: '已公布成绩', text: '可在下方逐门核对成绩与学分。' }
  return { title: '成绩整体稳定', text: `当前平均 ${average.value} 分，可重点关注《${focus.value.name}》并继续保持其他课程的学习状态。` }
})
function makeupText(value) {
  if (!value) return '补考时间待学院安排'
  return value.length > 16 ? value.slice(0, 16) : value
}

async function exportTranscript() {
  if (exporting.value) return
  exporting.value = true
  notice.value = ''
  try { await downloadCsv('/student/grades/export' + query.value, termId.value ? '个人成绩单-' + courses.value[0].termName + '.csv' : '个人成绩单-全部学期.csv')
    notice.value = '已导出所选范围的已公布成绩，不包含试算值。' }
  catch (error) { notice.value = error.message || '导出失败，请稍后重试。' }
  finally { exporting.value = false }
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
            <span>学习总览</span><i aria-hidden="true">·</i>
            <span>{{ overview?.className || '待分班' }}</span><i aria-hidden="true">·</i>
            <span class="mono">{{ overview?.studentNo || session.user.username }}</span>
          </p>
        </div>
      </div>
    </div>
    <div class="page-actions"><TermSelect v-model="termId" :disabled="exporting" /><RouterLink class="button button--soft" :to="{ name: 'student-courses', query: { termId: termId || undefined } }">课程与成绩</RouterLink><button class="button button--dark" type="button" :disabled="exporting || !published.length" @click="exportTranscript"><i class="icon i-floppy-disk" aria-hidden="true"></i>{{ exporting ? '正在导出…' : '导出个人成绩单' }}</button></div>
  </div>
  <p v-if="notice" class="student-notice" role="status">{{ notice }}</p>
  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <section v-else-if="!courses.length" class="panel problem-panel"><span class="problem-icon"><i class="icon i-tray"></i></span><h2>{{ termId ? '本学期没有课程' : '暂未加入课程' }}</h2><p>{{ termId ? '可切换到其他学期查看。' : '请联系任课教师核对课程名单。' }}</p>
    <button v-if="termId" class="button button--soft" @click="termId = ''">查看全部学期</button></section>
  <template v-else>
    <p v-if="overviewResource.status.value === 'error'" class="form-alert" role="alert">{{ overviewResource.message.value }} <button type="button" class="button button--text" @click="overviewResource.reload">重试</button></p>
    <dl class="student-metrics"><div v-for="[label, value, suffix] in metrics" :key="label" class="panel"><dt>{{ label }}</dt><dd class="mono">{{ value }}<small>{{ suffix }}</small></dd></div></dl>

    <div class="student-dashboard-grid">
      <section class="olive-card student-overview-hero">
        <header><h2>个人学业画像</h2><StatusBadge :label="published.length ? '数据已更新' : '等待公布'" tone="green" /></header>
        <div class="student-average"><strong class="mono">{{ average ?? '—' }}</strong><span>加权平均分</span></div>
        <div class="student-passbar"><progress class="progress progress--light" :value="passCount" :max="published.length || 1"></progress><span>{{ passCount }}/{{ published.length }} 门及格</span></div>
        <div class="student-insight"><i class="icon i-notebook"></i><div><strong>{{ insight.title }}</strong><p>{{ insight.text }}</p></div></div>
      </section>
      <section class="panel student-distribution"><div class="panel-heading"><div><h2>成绩结构</h2><p>只统计已公布成绩</p></div><span class="badge">{{ published.length }} 门</span></div><ScoreDistributionChart :items="distribution" compact /></section>
    </div>

    <TermProjection :key="termId" :courses="courses" />

    <div class="student-learning-grid">
      <section class="panel table-panel">
        <div class="panel-heading section-heading"><div><h2>课程表现</h2><p>点击课程查看成绩与公布时间</p></div><span class="muted">{{ courses.length }} 门</span></div>
        <div class="table-wrap"><table><thead><tr><th>课程</th><th>成绩</th><th>学习状态</th><th>操作</th></tr></thead><tbody>
          <tr v-for="course in courses" :key="course.courseId"><td><div class="student-course-name"><strong>{{ course.name }}</strong><small>{{ course.code }} · {{ course.teacherName }} · {{ course.credits }} 学分</small></div></td><td><strong v-if="course.published && course.score != null" class="mono student-course-score" :class="{ 'danger-text': course.score < 60 }">{{ course.score }}</strong><span v-else class="muted">待公布</span></td><td><StatusBadge :label="!course.published ? '待公布' : course.score < 60 ? '需巩固' : course.score >= 90 ? '优势课程' : '正常'" :tone="!course.published ? 'neutral' : course.score < 60 ? 'red' : 'green'" /></td><td><RouterLink class="button button--text" :to="{ name: 'student-grade', params: { courseId: course.courseId }, query: { termId: termId || undefined } }">查看<i class="icon i-arrow-right"></i></RouterLink></td></tr>
        </tbody></table></div>
      </section>
      <aside class="panel pending-panel"><div class="panel-heading section-heading"><div><h2>待公布课程</h2><p>成绩确认后会自动显示</p></div><span class="badge badge--amber">{{ pending.length }}</span></div><ul v-if="pending.length"><li v-for="course in pending" :key="course.courseId"><span class="pending-icon"><i class="icon i-clock"></i></span><div><strong>{{ course.name }}</strong><small>{{ course.teacherName }}</small></div></li></ul><div v-else class="chart-empty"><i class="icon i-check-circle"></i><p>全部课程成绩均已公布</p></div><div class="transcript-note"><i class="icon i-info"></i><p>个人成绩单使用 UTF-8 CSV 格式，可直接用 Excel 打开，不包含未公布成绩。</p></div></aside>
    </div>
    <section v-if="overview?.resits?.length" class="panel resit-panel">
      <div class="panel-heading section-heading">
        <div><h2>补考安排</h2><p>不及格课程保留原成绩，补考时间以学期通知为准</p></div>
        <span class="badge badge--red">{{ overview.resits.length }} 门</span>
      </div>
      <ul>
        <li v-for="item in overview.resits" :key="item.courseId">
          <span><strong>{{ item.courseName }}</strong><small>{{ item.termName }} · {{ item.credits }} 学分 · 原成绩 {{ item.score }} 分</small></span>
          <b>{{ makeupText(item.makeupAt) }}</b>
        </li>
      </ul>
    </section>
  </template>
</template>

<style scoped>
.student-head { display: flex; align-items: center; gap: 12px; }
.student-avatar { display: grid; place-items: center; width: 44px; height: 44px; border-radius: 50%; background: linear-gradient(145deg, #2a5450, #1b3f42); color: #f4fbf5; font-size: 18px; font-weight: 600; box-shadow: 0 4px 12px #1c465026; }
.student-name { font-size: 24px; line-height: 1.15; letter-spacing: -.012em; }
.student-meta { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 3px; color: var(--muted); font-size: 12.5px; }
.student-meta i { font-style: normal; opacity: .45; }
.student-meta .mono { color: var(--ink); }
.resit-panel { margin-top: 16px; overflow: hidden; }
.resit-panel ul { list-style: none; margin: 0; padding: 0 18px 12px; }
.resit-panel li { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 11px 0; border-top: 1px solid var(--line); }
.resit-panel li span { display: grid; }
.resit-panel li small { color: var(--muted); }
.resit-panel li b { color: var(--danger); font-size: 13px; }
.student-notice { padding: 10px 13px; margin-bottom: 14px; border-radius: 9px; background: #edf2e7; color: #405436; }
.student-metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; margin-bottom: 16px; }
.student-metrics > div { padding: 16px 19px; }
.student-metrics dt { color: var(--muted); font-size: 12px; }
.student-metrics dd { font-size: clamp(25px, 2.7vw, 35px); line-height: 1.3; font-weight: 650; }
.student-metrics small { margin-left: 4px; color: var(--muted); font-size: 11px; }
.student-dashboard-grid { display: grid; grid-template-columns: minmax(320px, 1fr) minmax(380px, 1.2fr); gap: 16px; margin-bottom: 16px; }
.student-overview-hero { padding: 20px 22px; background: linear-gradient(145deg, #234d4aeF, #173d42f2); color: #f5fbf7; border-color: #ffffff70; }
.student-overview-hero .student-average strong { color: #f5fbf7; }
.student-overview-hero header .badge { color: #f6faef; background: #ffffff1c; }
.student-average { display: flex; align-items: baseline; gap: 12px; margin: 15px 0 12px; }
.student-average strong { font-size: clamp(44px, 5vw, 64px); line-height: 1; }
.student-average span { color: #e9efe1; }
.student-passbar { display: grid; grid-template-columns: 1fr auto; align-items: center; gap: 10px; color: #edf2e5; font-size: 12px; }
.student-insight { display: flex; gap: 10px; margin-top: 18px; padding-top: 15px; border-top: 1px solid #ffffff26; }
.student-insight > .icon { margin-top: 3px; font-size: 20px; }
.student-insight p { margin-top: 4px; color: #e8eee0; font-size: 12px; line-height: 1.65; }
.student-distribution { padding: 18px 20px 12px; }
.student-learning-grid { display: grid; grid-template-columns: minmax(0, 1.55fr) minmax(265px, .7fr); gap: 16px; }
.student-course-name { display: grid; }
.student-course-name small { color: var(--muted); }
.student-course-score { font-size: 18px; }
.pending-panel ul { list-style: none; padding: 0 18px; margin: 0; }
.pending-panel li { display: flex; align-items: center; gap: 10px; padding: 12px 0; border-top: 1px solid var(--line); }
.pending-panel li > div { display: grid; }
.pending-panel li small { color: var(--muted); }
.pending-icon { display: grid; place-items: center; width: 34px; height: 34px; border-radius: 50%; background: #f0f2eb; color: #667458; }
.transcript-note { display: flex; align-items: flex-start; gap: 8px; margin: 16px 18px 18px; padding: 12px; border-radius: 10px; background: #f2f4ee; color: var(--muted); }
.transcript-note p { font-size: 12px; }
.transcript-note .icon { margin-top: 3px; }
@media (max-width: 1000px) { .student-dashboard-grid, .student-learning-grid { grid-template-columns: 1fr; } }
@media (max-width: 650px) { .student-metrics { grid-template-columns: repeat(2, 1fr); gap: 9px; } }
</style>
