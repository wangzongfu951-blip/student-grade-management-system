<script setup>
import { computed, ref } from 'vue'
import RequestState from '../components/RequestState.vue'
import ScoreDistributionChart from '../components/ScoreDistributionChart.vue'
import StatusBadge from '../components/StatusBadge.vue'
import TermSelect from '../components/TermSelect.vue'
import { useResource } from '../use-resource'
import { useSession } from '../session'

const session = useSession()
const termId = ref('')
const { data, status, message, reload } = useResource(() => `/teacher/overview${termId.value ? `?termId=${termId.value}` : ''}`)
const overview = computed(() => data.value)
const openCourses = computed(() => (overview.value?.courses ?? [])
  .filter(c => c.total > 0 && c.confirmedClasses < c.totalClasses)
  .sort((a, b) => b.unentered - a.unentered))
const nextCourse = computed(() => openCourses.value[0])
const concreteTask = computed(() => overview.value?.warnings.find(w =>
  w.courseId === nextCourse.value?.courseId && w.risk === 'MISSING'))
function gradeRoute(item) {
  return { name: 'grades', params: { courseId: item.courseId, classId: item.classId }, query: { focus: item.studentId } }
}
function courseRoute(course) {
  return { name: 'grade-entry', query: { courseId: course.courseId, termId: termId.value || undefined } }
}
const completion = computed(() => overview.value?.total ? Math.round(overview.value.entered / overview.value.total * 100) : 0)
const metrics = computed(() => overview.value ? [
  { label: '负责课程', value: overview.value.courseCount, suffix: '门', icon: 'i-book-open' },
  { label: '覆盖学生', value: overview.value.studentCount, suffix: '人', icon: 'i-users-three' },
  { label: '成绩录入', value: `${overview.value.entered}/${overview.value.total}`, suffix: '', icon: 'i-list-checks' },
  { label: '平均成绩', value: format(overview.value.average), suffix: overview.value.average == null ? '' : '分', icon: 'i-chart-bar' },
] : [])
const actionNames = {
  APPEAL_HANDLE: '处理成绩异议',
  SHEET_CONFIRM: '确认并公布成绩', MEMBER_REMOVE: '移出课程成员', CLASS_DELETE: '删除班级',
  CLASS_RENAME: '修改班级名称', STUDENT_MOVE_CLASS: '调整学生班级',
}
function format(value, suffix = '') { return value == null ? '—' : `${value}${suffix}` }
function activity(action) { return actionNames[action] || '完成关键操作' }
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy">
      <h1>教学总览</h1>
      <p>{{ session.user.displayName }}，集中查看教学进度和需要关注的学生。</p>
    </div>
    <div class="page-actions">
      <TermSelect v-model="termId" />
      <RouterLink class="button button--soft" :to="{ name: 'courses' }"><i class="icon i-book-open"></i>管理课程</RouterLink>
      <RouterLink class="button button--dark" :to="{ name: 'analytics' }"><i class="icon i-chart-bar"></i>成绩分析</RouterLink>
    </div>
  </div>

  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <template v-else-if="overview">
    <section v-if="nextCourse" class="panel next-task" aria-label="下一项教学任务">
      <i class="icon i-note-pencil" aria-hidden="true"></i>
      <div>
        <h2>{{ concreteTask ? '继续录入' : '复核待公布成绩' }} · {{ nextCourse.name }}</h2>
        <p>{{ nextCourse.termName }} · {{ concreteTask ? concreteTask.className + '，本课程还差 ' + nextCourse.unentered + ' 份' : '本课程已填齐，请核对分项与零分原因' }} · 共 {{ openCourses.length }} 门待完成</p>
      </div>
      <RouterLink class="button button--dark" :to="concreteTask ? gradeRoute(concreteTask) : courseRoute(nextCourse)">
        {{ concreteTask ? '定位未录入学生' : '核对成绩册' }} <i class="icon i-arrow-right" aria-hidden="true"></i>
      </RouterLink>
    </section>
    <dl class="teacher-metrics">
      <div v-for="metric in metrics" :key="metric.label" class="panel teacher-metric">
        <span class="teacher-metric-icon"><i class="icon" :class="metric.icon"></i></span>
        <dt>{{ metric.label }}</dt>
        <dd class="mono">{{ metric.value }}<small>{{ metric.suffix }}</small></dd>
      </div>
    </dl>

    <div class="teacher-dashboard-grid">
      <section class="olive-card teaching-progress">
        <header><h2>成绩录入进度</h2><StatusBadge :label="`${overview.confirmedCourses} 门课程已完成`" tone="green" /></header>
        <div class="hero-value"><strong>{{ completion }}<span>%</span></strong><span>总体完成率</span></div>
        <progress class="progress progress--light" :value="overview.entered" :max="overview.total || 1" aria-label="成绩录入进度"></progress>
        <dl class="hero-stats">
          <div><dt>已录入</dt><dd>{{ overview.entered }}</dd></div>
          <div><dt>待录入</dt><dd>{{ overview.unentered }}</dd></div>
          <div><dt>及格率</dt><dd>{{ format(overview.passRate, '%') }}</dd></div>
          <div><dt>优秀率</dt><dd>{{ format(overview.excellentRate, '%') }}</dd></div>
        </dl>
      </section>

      <section class="panel distribution-panel">
        <div class="panel-heading"><div><h2>成绩分布</h2><p>全部在授课程的已录入成绩</p></div><span class="badge">{{ overview.entered }} 份</span></div>
        <ScoreDistributionChart :items="overview.distribution" compact />
      </section>
    </div>

    <section class="panel table-panel course-progress-panel">
      <div class="panel-heading section-heading"><div><h2>课程运行概况</h2><p>点击课程进入成绩分析，快速定位异常与待办</p></div><span class="muted">{{ overview.courses.length }} 门课程</span></div>
      <div v-if="overview.courses.length" class="table-wrap">
        <table>
          <thead><tr><th>课程</th><th>录入进度</th><th>平均分</th><th>及格率</th><th>成绩册</th><th>操作</th></tr></thead>
          <tbody><tr v-for="course in overview.courses" :key="course.courseId">
            <td><div class="course-table-name"><strong>{{ course.name }}</strong><small class="mono">{{ course.code }}</small></div></td>
            <td><div class="table-progress"><progress class="progress progress--olive" :value="course.entered" :max="course.total || 1"></progress><span class="mono">{{ course.entered }}/{{ course.total }}</span></div></td>
            <td class="mono">{{ format(course.average) }}</td>
            <td class="mono">{{ format(course.passRate, '%') }}</td>
            <td><StatusBadge :label="`${course.confirmedClasses}/${course.totalClasses} 已确认`" :tone="course.totalClasses && course.confirmedClasses === course.totalClasses ? 'green' : 'neutral'" /></td>
            <td>
              <RouterLink v-if="course.total && course.confirmedClasses < course.totalClasses" class="button button--text"
                          :to="courseRoute(course)">{{ course.unentered ? '录入' : '复核' }}</RouterLink>
              <RouterLink class="button button--text" :to="{ name: 'analytics', query: { courseId: course.courseId } }">分析<i class="icon i-arrow-right"></i></RouterLink></td>
          </tr></tbody>
        </table>
      </div>
      <div v-else class="problem-panel"><p>创建课程并加入学生后，这里会展示教学数据。</p><RouterLink class="button button--soft" :to="{ name: 'courses' }">去创建课程</RouterLink></div>
    </section>

    <div class="teacher-bottom-grid">
      <section class="panel attention-panel">
        <div class="panel-heading section-heading"><div><h2>学业预警与待办</h2><p>不及格和未录入分开处理</p></div><span class="badge badge--amber">{{ overview.warnings.length }} 项</span></div>
        <ul v-if="overview.warnings.length" class="attention-list">
          <li v-for="item in overview.warnings.slice(0, 6)" :key="`${item.courseId}-${item.studentId}`">
            <span class="attention-icon"><i class="icon" :class="item.risk === 'FAILED' ? 'i-warning-circle' : 'i-note-pencil'"></i></span>
            <span class="attention-copy"><strong>{{ item.name }} · {{ item.courseName }}</strong><small>{{ item.className }} / {{ item.studentNo }}</small></span>
            <StatusBadge :label="item.risk === 'FAILED' ? `${item.score} 分` : '待录入'" :tone="item.risk === 'FAILED' ? 'red' : 'amber'" />
            <RouterLink :to="gradeRoute(item)" :aria-label="'查看' + item.name + '的成绩记录'"><i class="icon i-caret-right"></i></RouterLink>
          </li>
        </ul>
        <div v-else class="chart-empty"><i class="icon i-check-circle"></i><p>当前没有成绩预警或待录入项目</p></div>
      </section>

      <section class="panel activity-panel">
        <div class="panel-heading section-heading"><div><h2>最近操作</h2><p>关键业务动作自动留痕</p></div><RouterLink class="button button--text" :to="{ name: 'audit' }">全部记录</RouterLink></div>
        <ol v-if="overview.recentActivities.length" class="activity-list">
          <li v-for="entry in overview.recentActivities" :key="entry.id"><span class="activity-dot"></span><div><strong>{{ activity(entry.action) }}</strong><small>{{ entry.createdAt }}</small></div></li>
        </ol>
        <div v-else class="chart-empty"><i class="icon i-clock"></i><p>完成确认、转班等操作后会自动记录</p></div>
      </section>
    </div>
  </template>
</template>

<style scoped>
.next-task { display:flex; flex-wrap:wrap; gap:14px; align-items:center; padding:16px 20px; margin-bottom:var(--gap); }
.next-task > i { display:grid; place-items:center; width:40px; height:40px; background:#d9ede1; color:#225b48; font-size:20px; border-radius:12px; }
.next-task > div { flex:1 1 240px; min-width:0; overflow-wrap:anywhere; }
.next-task h2 { font-size:16px; }
.next-task p { margin-top:3px; font-size:13px; color:var(--muted); }

.teacher-metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; margin-bottom: 16px; }
.teacher-metric { position: relative; padding: 18px 20px; overflow: hidden; }
.teacher-metric dt { color: var(--muted); font-size: 12px; }
.teacher-metric dd { margin-top: 7px; font-size: clamp(25px, 2.8vw, 36px); font-weight: 650; line-height: 1.2; }
.teacher-metric dd small { margin-left: 5px; color: var(--muted); font-size: 12px; font-weight: 500; }
.teacher-metric-icon { position: absolute; right: 16px; top: 16px; display: grid; place-items: center; width: 35px; height: 35px; border-radius: 10px; background: var(--soft); color: #536245; font-size: 18px; }
.teacher-dashboard-grid { display: grid; grid-template-columns: minmax(280px, .9fr) minmax(380px, 1.35fr); gap: 16px; margin-bottom: 16px; }
.teaching-progress { padding: 20px 22px; background: linear-gradient(145deg, #234d4aeF, #173d42f2); color: #f5fbf7; border-color: #ffffff70; }
.teaching-progress .hero-value, .teaching-progress .hero-value > span { color: #f5fbf7; }
.teaching-progress .hero-stats { border-top-color: #ffffff35; }
.teaching-progress .hero-stats dt { color: #dcebe5; }
.teaching-progress header .badge { color: #f6faef; background: #ffffff1c; }
.distribution-panel { padding: 18px 20px 12px; }
.course-progress-panel { margin-bottom: 16px; }
.course-table-name { display: grid; }
.course-table-name small { color: var(--muted); }
.table-progress { display: grid; grid-template-columns: minmax(75px, 120px) auto; align-items: center; gap: 9px; }
.table-progress span { font-size: 12px; color: var(--muted); }
.teacher-bottom-grid { display: grid; grid-template-columns: minmax(0, 1.5fr) minmax(280px, .8fr); gap: 16px; }
.attention-list, .activity-list { list-style: none; padding: 0 18px 14px; margin: 0; }
.attention-list li { display: flex; align-items: center; gap: 11px; padding: 11px 0; border-top: 1px solid var(--line); }
.attention-icon { display: grid; place-items: center; width: 34px; height: 34px; flex: none; border-radius: 50%; background: #f6eee7; color: #8b5548; font-size: 17px; }
.attention-copy { display: grid; min-width: 0; flex: 1; }
.attention-copy strong, .attention-copy small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.attention-copy small { color: var(--muted); }
.activity-list { position: relative; }
.activity-list li { display: flex; align-items: flex-start; gap: 10px; padding: 10px 0; }
.activity-dot { width: 8px; height: 8px; margin-top: 6px; border: 2px solid #7c8c69; border-radius: 50%; box-shadow: 0 0 0 4px #eef1e9; }
.activity-list div { display: grid; }
.activity-list small { color: var(--muted); }
.teaching-progress .hero-value { gap: 8px; margin: 10px 0 12px; }
.teaching-progress .hero-value strong { font-size: clamp(34px, 3.2vw, 52px); }
.teaching-progress .hero-value > span { font-size: 12px; }
.teaching-progress :deep(.hero-stats) { gap: 8px 12px; }
.teaching-progress :deep(.hero-stats dd) { font-size: clamp(17px, 1.45vw, 21px); }
@media (max-width: 1050px) { .teacher-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); } .teacher-dashboard-grid, .teacher-bottom-grid { grid-template-columns: 1fr; } }
@media (max-width: 600px) { .teacher-metrics { gap: 9px; } .teacher-metric { padding: 14px; } .teacher-metric-icon { display: none; } .attention-list li { flex-wrap:wrap; } }
</style>
