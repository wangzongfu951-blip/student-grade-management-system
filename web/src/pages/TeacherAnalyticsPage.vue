<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import GlassSelect from '../components/GlassSelect.vue'
import RequestState from '../components/RequestState.vue'
import ScoreDistributionChart from '../components/ScoreDistributionChart.vue'
import StatusBadge from '../components/StatusBadge.vue'
import { downloadCsv } from '../download'
import { useResource } from '../use-resource'

const route = useRoute()
const selectedCourse = ref(/^\d+$/.test(route.query.courseId) ? String(route.query.courseId) : '')
const search = ref('')
const classFilter = ref('all')
const riskFilter = ref('all')
const exporting = ref(false)
const notice = ref('')
const courseResource = useResource(() => '/courses')
const courses = computed(() => courseResource.data.value || [])
const analyticsResource = useResource(() => selectedCourse.value ? `/courses/${selectedCourse.value}/analytics` : null)
const analysis = computed(() => analyticsResource.data.value)
const filters = [['all', '全部'], ['FAILED', '不及格'], ['MISSING', '待录入'], ['passed', '及格'], ['boundary', '55–59 分']]
const courseOptions = computed(() => courses.value.map(course => ({
  value: String(course.id),
  label: course.name,
  hint: `${course.code} · ${course.termName || ''}`.trim(),
})))
const classOptions = computed(() => [
  { value: 'all', label: '全部班级' },
  ...((analysis.value?.classes ?? []).map(item => ({ value: String(item.classId), label: item.className }))),
])
const metrics = computed(() => analysis.value ? [
  ['课程人数', analysis.value.total, '人'], ['平均成绩', format(analysis.value.average), ''],
  ['及格率', format(analysis.value.passRate, '%'), ''], ['优秀率', format(analysis.value.excellentRate, '%'), ''],
  ['待录入', analysis.value.unentered, '人'],
] : [])
const visibleStudents = computed(() => {
  if (!analysis.value) return []
  const query = search.value.trim().toLowerCase()
  return analysis.value.students.filter(student => {
    const matchesClass = classFilter.value === 'all' || String(student.classId) === classFilter.value
    const matchesRisk = riskFilter.value === 'all'
      || (riskFilter.value === 'passed' && student.risk === 'NONE')
      || (riskFilter.value === 'boundary' && student.score >= 55 && student.score < 60)
      || student.risk === riskFilter.value
    return matchesClass && matchesRisk && `${student.name} ${student.studentNo}`.toLowerCase().includes(query)
  })
})
const scope = computed(() => {
  const scores = visibleStudents.value.map(s => s.score).filter(Number.isInteger).sort((a, b) => a - b)
  const count = scores.length
  const passed = scores.filter(score => score >= 60).length
  return {
    count, missing: visibleStudents.value.length - count,
    median: count ? (scores[Math.floor((count - 1) / 2)] + scores[Math.floor(count / 2)]) / 2 : '—',
    pass: count ? (100 * passed / count).toFixed(1) + '%' : '—',
    boundary: scores.filter(score => score >= 55 && score < 60).length,
  }
})
const scoreRange = computed(() => {
  const scores = (analysis.value?.students || []).map(item => item.score).filter(Number.isInteger)
  return scores.length ? `${Math.min(...scores)}–${Math.max(...scores)} 分` : '暂无成绩'
})
watch(() => courseResource.data.value, items => {
  if (!items) return
  if (!items.length) { selectedCourse.value = ''; return }
  if (!items.some(item => String(item.id) === selectedCourse.value)) selectedCourse.value = String(items[0].id)
}, { immediate: true })
watch(() => route.query.courseId, value => { if (/^\d+$/.test(value)) selectedCourse.value = String(value) })
watch(selectedCourse, () => { search.value = ''; classFilter.value = 'all'; riskFilter.value = 'all'; notice.value = '' })
function format(value, suffix = '') { return value == null ? '—' : `${value}${suffix}` }
function clearFilters() { search.value = ''; classFilter.value = 'all'; riskFilter.value = 'all' }
async function exportGrades() {
  if (!analysis.value || exporting.value) return
  exporting.value = true
  notice.value = ''
  try {
    await downloadCsv(`/courses/${analysis.value.courseId}/grades/export`, `${analysis.value.code}-成绩单.csv`)
    notice.value = '成绩单已导出，包含当前课程全部成员已保存的成绩。'
  } catch (error) { notice.value = error.message || '导出失败，请稍后重试。' }
  finally { exporting.value = false }
}
</script>

<template>
  <div class="page-head analytics-head">
    <div class="page-head-copy"><h1>成绩分析中心</h1><p>从课程、班级到学生逐层定位教学问题。</p></div>
    <div v-if="analysis" class="page-actions">
      <RouterLink class="button button--soft" :to="{ name: 'course', params: { courseId: analysis.courseId } }">课程详情</RouterLink>
      <button class="button button--dark" type="button" :disabled="exporting" @click="exportGrades"><i class="icon i-floppy-disk"></i>{{ exporting ? '正在导出…' : '导出整门课程' }}</button>
    </div>
  </div>

  <RequestState v-if="courseResource.status.value !== 'ready'" :status="courseResource.status.value" :message="courseResource.message.value" @retry="courseResource.reload" />
  <section v-else-if="!courses.length" class="panel problem-panel"><h2>暂无可分析课程</h2><p>先创建课程并加入学生。</p><RouterLink class="button button--soft" :to="{ name: 'courses' }">前往课程管理</RouterLink></section>
  <template v-else>
    <div class="analytics-toolbar panel">
      <div class="course-selector"><span>分析课程</span><GlassSelect v-model="selectedCourse" :options="courseOptions" aria-label="选择分析课程" /></div>
      <span class="analytics-scope"><i class="icon i-info"></i>统计包含草稿；学生端仅展示已确认成绩</span>
    </div>
    <p v-if="notice" class="notice" role="status">{{ notice }}</p>
    <RequestState v-if="analyticsResource.status.value !== 'ready'" :status="analyticsResource.status.value" :message="analyticsResource.message.value" @retry="analyticsResource.reload" />
    <template v-else-if="analysis">
      <dl class="analytics-metrics">
        <div v-for="[label, value, suffix] in metrics" :key="label" class="panel"><dt>{{ label }}</dt><dd class="mono">{{ value }}<small>{{ suffix }}</small></dd></div>
      </dl>

      <div class="analytics-grid">
        <section class="panel analytics-distribution"><div class="panel-heading"><div><h2>分数段分布</h2><p>识别整体成绩结构与集中区间</p></div><span class="badge">分数范围 {{ scoreRange }}</span></div><ScoreDistributionChart :items="analysis.distribution" /></section>
        <section class="olive-card analysis-summary">
          <header><h2>课程质量概览</h2><i class="icon i-chart-pie-slice"></i></header>
          <div class="quality-ring" :style="{ '--rate': `${analysis.passRate || 0}%` }"><div><strong class="mono">{{ format(analysis.passRate, '%') }}</strong><span>课程及格率</span></div></div>
          <dl><div><dt>已确认成绩册</dt><dd>{{ analysis.confirmedClasses }}/{{ analysis.totalClasses }}</dd></div><div><dt>不及格人数</dt><dd>{{ analysis.failed }}</dd></div><div><dt>待完成人数</dt><dd>{{ analysis.unentered }}</dd></div></dl>
        </section>
      </div>

      <section class="panel class-analysis">
        <div class="panel-heading section-heading"><div><h2>班级对比</h2><p>对比各班录入进度、平均分与及格率</p></div><span class="muted">{{ analysis.classes.length }} 个班级</span></div>
        <div class="class-analysis-grid">
          <article v-for="item in analysis.classes" :key="item.classId" class="class-analysis-card">
            <div class="class-card-head"><div><strong>{{ item.className }}</strong><small>{{ item.total }} 名学生</small></div><StatusBadge :label="item.sheetStatus === 'CONFIRMED' ? '已确认' : '草稿'" :tone="item.sheetStatus === 'CONFIRMED' ? 'green' : 'amber'" /></div>
            <div class="class-card-numbers"><span><small>平均分</small><strong class="mono">{{ format(item.average) }}</strong></span><span><small>及格率</small><strong class="mono">{{ format(item.passRate, '%') }}</strong></span><span><small>待录入</small><strong class="mono">{{ item.unentered }}</strong></span></div>
            <progress class="progress progress--olive" :value="item.entered" :max="item.total || 1" :aria-label="`${item.className}录入进度`"></progress>
            <RouterLink class="button button--text" :to="{ name: 'grades', params: { courseId: analysis.courseId, classId: item.classId } }">进入成绩册<i class="icon i-arrow-right"></i></RouterLink>
          </article>
        </div>
      </section>

      <section class="panel table-panel student-analysis">
        <div class="panel-heading section-heading"><div><h2>学生成绩明细</h2><p>按班级、风险状态或姓名快速筛选</p></div><span class="muted">{{ visibleStudents.length }}/{{ analysis.total }} 人</span></div>
        <div class="toolbar analysis-filterbar">
          <label class="search-field"><i class="icon i-magnifying-glass"></i><input v-model="search" type="search" placeholder="姓名或学号" aria-label="搜索学生姓名或学号"></label>
          <GlassSelect v-model="classFilter" :options="classOptions" size="sm" aria-label="按班级筛选" />
          <div class="segmented"><button v-for="[key, label] in filters" :key="key" type="button" :aria-pressed="riskFilter === key" @click="riskFilter = key">{{ label }}</button></div>
        </div>
        <div class="scope" role="status">
          <strong>当前筛选 · {{ visibleStudents.length }} 人</strong>
          <span>已录 {{ scope.count }} 人</span><span>待录 {{ scope.missing }} 人</span>
          <span>中位数 {{ scope.median }}</span><span>及格率 {{ scope.pass }}</span>
          <span>55–59 分 {{ scope.boundary }} 人</span>
          <button class="button button--text" @click="clearFilters">重置筛选</button>
        </div>
        <div v-if="visibleStudents.length" class="table-wrap"><table>
          <thead><tr><th>学生</th><th>班级</th><th>成绩</th><th>状态</th><th>成绩册</th></tr></thead>
          <tbody><tr v-for="student in visibleStudents" :key="student.studentId" :class="{ 'invalid-row': student.risk === 'FAILED' }">
            <td><div class="course-table-name"><strong>{{ student.name }}</strong><small class="mono">{{ student.studentNo }}</small></div></td><td>{{ student.className }}</td>
            <td><strong v-if="student.score != null" class="analysis-score mono" :class="{ 'danger-text': student.score < 60 }">{{ student.score }}</strong><span v-else class="muted">—</span></td>
            <td><StatusBadge :label="student.risk === 'FAILED' ? '不及格' : student.risk === 'MISSING' ? '待录入' : student.score >= 90 ? '优秀' : '正常'" :tone="student.risk === 'FAILED' ? 'red' : student.risk === 'MISSING' ? 'amber' : 'green'" /></td>
            <td>
              <RouterLink class="button button--text" :to="{ name: 'grades', params: { courseId: analysis.courseId, classId: student.classId }, query: { focus: student.studentId } }">
                {{ student.sheetStatus === 'CONFIRMED' ? '查看已确认' : '进入草稿' }} →
              </RouterLink>
            </td>
          </tr></tbody>
        </table></div>
        <div v-else class="problem-panel"><p>没有符合条件的学生。</p><button class="button button--soft" type="button" @click="clearFilters">清除筛选</button></div>
      </section>
    </template>
  </template>
</template>

<style scoped>
.analytics-toolbar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; padding: 12px 16px; margin-bottom: 14px; }
.course-selector { display: flex; align-items: center; gap: 10px; font-size: 12px; color: var(--muted); }
.course-selector :deep(.glass-select) { min-width: min(330px, 60vw); }
.analytics-scope { display: inline-flex; align-items: center; gap: 6px; color: var(--muted); font-size: 12px; }
.notice { padding: 10px 13px; margin-bottom: 14px; border-radius: 9px; background: #edf2e7; color: #405436; }
.analytics-metrics { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; margin-bottom: 16px; }
.analytics-metrics > div { padding: 14px 17px; }
.analytics-metrics dt { color: var(--muted); font-size: 12px; }
.analytics-metrics dd { font-size: 28px; line-height: 1.3; font-weight: 650; }
.analytics-metrics small { margin-left: 4px; color: var(--muted); font-size: 11px; }
.analytics-grid { display: grid; grid-template-columns: minmax(0, 1.8fr) minmax(250px, .8fr); gap: 16px; margin-bottom: 16px; }
.analytics-distribution { padding: 18px 20px; }
.analysis-summary { padding: 19px 20px; background: linear-gradient(145deg, #234d4aeF, #173d42f2); color: #f5fbf7; border-color: #ffffff70; }
.analysis-summary dt { color: #dcebe5; }
.quality-ring { display: grid; place-items: center; width: 146px; height: 146px; margin: 14px auto; border-radius: 50%; background: conic-gradient(#f3f7e9 var(--rate), #ffffff24 0); }
.quality-ring::before { content: ''; grid-area: 1/1; width: 110px; height: 110px; border-radius: 50%; background: #4d5e3e; }
.quality-ring > div { z-index: 1; grid-area: 1/1; display: grid; text-align: center; }
.quality-ring strong { font-size: 25px; }
.quality-ring span { color: #e8eedf; font-size: 11px; }
.analysis-summary dl { display: grid; gap: 7px; }
.analysis-summary dl div { display: flex; justify-content: space-between; color: #eef3e7; font-size: 12px; }
.analysis-summary dd { color: #fff; font-weight: 650; }
.class-analysis { margin-bottom: 16px; }
.class-analysis-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(230px, 1fr)); gap: 12px; padding: 0 18px 18px; }
.class-analysis-card { padding: 14px; border: 1px solid var(--line); border-radius: 11px; background: #fafbf8; }
.class-card-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 8px; }
.class-card-head > div { display: grid; }
.class-card-head small { color: var(--muted); }
.class-card-numbers { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin: 15px 0 10px; }
.class-card-numbers span { display: grid; }
.class-card-numbers small { color: var(--muted); }
.class-card-numbers strong { font-size: 20px; }
.class-analysis-card .button { padding-left: 0; }
.analysis-filterbar, .analysis-filterbar .segmented { flex-wrap: wrap; }
.analysis-filterbar .segmented { margin: 0; }
.scope { padding: 10px 16px; display: flex; align-items: center; gap: 8px 18px; flex-wrap: wrap; background: #e6f2ed; color:#244742; font-size: 13px; }
.scope button { margin-left: auto; }
.analysis-score { font-size: 17px; }
@media (max-width: 1120px) { .analytics-metrics { grid-template-columns: repeat(3, 1fr); } }
@media (max-width: 900px) { .analytics-grid { grid-template-columns: 1fr; } }
@media (max-width: 620px) { .analytics-metrics { grid-template-columns: repeat(2, 1fr); gap: 8px; } .analytics-scope { align-items: flex-start; } .course-selector { display: grid; } .course-selector :deep(.glass-select) { min-width: min(330px, 78vw); } .analysis-filterbar .segmented { order: 3; width: 100%; overflow-x: auto; } }
</style>
