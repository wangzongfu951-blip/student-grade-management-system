<script setup>
import { computed, ref } from 'vue'
import CourseDialog from '../components/CourseDialog.vue'
import RequestState from '../components/RequestState.vue'
import StatusBadge from '../components/StatusBadge.vue'
import TermSelect from '../components/TermSelect.vue'
import { useResource } from '../use-resource'

const termId = ref('')
const { data, status, message, reload } = useResource(() => `/courses${termId.value ? `?termId=${termId.value}` : ''}`)
const search = ref('')
const filter = ref('all')
const creating = ref(false)
const notice = ref('')
const filters = [['all', '全部课程'], ['pending', '待确认'], ['confirmed', '已确认']]
const courses = computed(() => data.value || [])
const visible = computed(() => {
  const query = search.value.trim().toLowerCase()
  return courses.value.filter(course => {
    const matchesState = filter.value === 'all' || (filter.value === 'confirmed' ? course.allConfirmed : !course.allConfirmed)
    return matchesState && `${course.name} ${course.code}`.toLowerCase().includes(query)
  })
})

const totals = computed(() => courses.value.reduce((sum, course) => ({
  members: sum.members + course.studentCount,
  unentered: sum.unentered + course.unentered,
  failed: sum.failed + course.failed,
  confirmed: sum.confirmed + Number(course.allConfirmed)
}), { members: 0, unentered: 0, failed: 0, confirmed: 0 }))

const metrics = computed(() => [
  ['课程数', courses.value.length], ['已确认课程', totals.value.confirmed],
  ['未录入', totals.value.unentered], ['不及格', totals.value.failed]
])

function clearFilters() {
  search.value = ''
  filter.value = 'all'
}

function created() {
  clearFilters()
  notice.value = '课程已创建。'
  reload()
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy"><h1>我的授课</h1><p>按学期管理课程、学分与成绩册。</p></div>
    <div v-if="status === 'ready'" class="page-actions">
      <TermSelect v-model="termId" />
      <label v-if="courses.length" class="search-field">
        <i class="icon i-magnifying-glass" aria-hidden="true"></i>
        <input v-model="search" type="search" placeholder="搜索课程名称或代码" aria-label="搜索课程名称或代码">
      </label>
      <button type="button" class="button button--dark" @click="notice = ''; creating = true">
        <i class="icon i-plus" aria-hidden="true"></i>新建课程
      </button>
    </div>
  </div>
  <p v-if="notice" class="notice" role="status">{{ notice }}</p>
  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <section v-else-if="!courses.length" class="panel problem-panel">
    <span class="problem-icon"><i class="icon i-book-open" aria-hidden="true"></i></span>
    <h2>还没有课程</h2>
    <p>当前账号暂无负责的课程。</p>
  </section>
  <template v-else>
    <div class="segmented" role="group" aria-label="课程状态筛选">
      <button v-for="[key, label] in filters" :key="key" type="button" :aria-pressed="filter === key" @click="filter = key">{{ label }}</button>
    </div>
    <div class="overview-grid">
      <section class="olive-card overview-hero">
        <header><h2>录入概况</h2><span class="badge">{{ courses.length }} 门课程</span></header>
        <div class="hero-value"><strong>{{ totals.members - totals.unentered }}<span> / {{ totals.members }}</span></strong><span>已录入</span></div>
        <progress class="progress progress--light" :value="totals.members - totals.unentered" :max="totals.members || 1" aria-label="我的授课录入进度"></progress>
        <div class="stage-legend"><span><i class="stage-dot stage-dot-2" aria-hidden="true"></i>未录入 {{ totals.unentered }}</span><span><i class="stage-dot stage-dot-1" aria-hidden="true"></i>不及格 {{ totals.failed }}</span></div>
      </section>
      <dl class="metric-strip dashboard-kpis">
        <div v-for="[label, value] in metrics" :key="label"><dt>{{ label }}</dt><dd>{{ value }}</dd></div>
      </dl>
      <section class="panel courses-panel" aria-labelledby="course-list-heading">
        <div class="panel-heading"><h2 id="course-list-heading">课程清单</h2></div>
        <div v-if="visible.length" class="course-items">
          <RouterLink v-for="course in visible" :key="course.id" class="course-card"
                      :to="{ name: 'course', params: { courseId: course.id } }" :aria-label="`查看${course.name}详情`">
            <div class="course-card-header">
              <small class="course-card-code"><span class="mono">{{ course.code }}</span> · {{ course.credits }} 学分</small>
              <StatusBadge :label="course.allConfirmed ? '已确认' : course.studentCount ? '待确认' : '无成员'"
                           :tone="course.allConfirmed ? 'green' : 'neutral'" />
            </div>
            <div class="course-card-copy"><strong>{{ course.name }}</strong><small>{{ course.termName }} · {{ course.category === 'ELECTIVE' ? '选修' : '必修' }}</small></div>
            <div class="course-card-footer">
              <dl class="course-stats">
                <div><dt>人数</dt><dd>{{ course.studentCount }}</dd></div>
                <div><dt>未录入</dt><dd>{{ course.unentered }}</dd></div>
                <div><dt>不及格</dt><dd>{{ course.failed }}</dd></div>
              </dl>
              <span class="course-arrow"><i class="icon i-caret-right" aria-hidden="true"></i></span>
            </div>
          </RouterLink>
        </div>
        <div v-else class="panel problem-panel">
          <h3>没有匹配的课程</h3>
          <button type="button" class="button button--soft" @click="clearFilters">清除筛选</button>
        </div>
      </section>
    </div>
  </template>
  <CourseDialog v-if="creating" operation="create-course" @saved="created" @close="creating = false" />
</template>

<style scoped>
.notice { margin-bottom: var(--gap); }
</style>
