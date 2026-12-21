<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import RequestState from '../components/RequestState.vue'
import TermSelect from '../components/TermSelect.vue'
import { useResource } from '../use-resource'

const route = useRoute()
const termId = ref(/^\d+$/.test(route.query.termId) ? route.query.termId : '')
const selectedCourse = ref(/^\d+$/.test(route.query.courseId) ? route.query.courseId : '')
const query = ref('')
const unfinished = ref(false)
const { data, status, message, reload } = useResource(() => `/courses${termId.value ? `?termId=${termId.value}` : ''}`)
const detailResource = useResource(() => selectedCourse.value ? `/courses/${selectedCourse.value}` : null)
const courses = computed(() => data.value || [])
const matches = computed(() => courses.value.filter(c =>
  (!unfinished.value || (!c.allConfirmed && c.studentCount > 0))
  && (c.name + ' ' + c.code).toLowerCase().includes(query.value.trim().toLowerCase())))
const detail = computed(() => detailResource.data.value)
const classes = computed(() => detail.value?.classes || [])
// 进入页面默认选中第一门课，下方直接显示班级，避免空白。
watch(matches, list => {
  if (!list.length) { if (status.value === 'ready') selectedCourse.value = ''; return }
  if (list.length && !list.some(course => String(course.id) === selectedCourse.value)) {
    selectedCourse.value = String(list[0].id)
  }
}, { immediate: true })
// 切换学期后上一门课可能已不在列表中，统一由上面的 watch 重新选择。
watch(termId, () => { selectedCourse.value = ''; query.value = '' })

function selectCourse(courseId) {
  selectedCourse.value = courseId
}

function courseState(course) {
  if (!course.studentCount) return { label: '待加成员', tone: 'is-draft' }
  if (course.allConfirmed) return { label: '已确认', tone: 'is-done' }
  if (course.unentered) return { label: `待录入 ${course.unentered}`, tone: 'is-pending' }
  return { label: '草稿', tone: 'is-draft' }
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy">
      <h1>成绩录入</h1>
      <p>先选课程，再选班级进入成绩册；按平时、考勤、期末与其他项折算总成绩。</p>
    </div>
    <div class="page-actions"><TermSelect v-model="termId" /></div>
  </div>
  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <section v-else-if="!courses.length" class="panel problem-panel">
    <span class="problem-icon"><i class="icon i-book-open" aria-hidden="true"></i></span>
    <h2>当前学期没有授课</h2>
    <p>切换学期或先创建课程。</p>
    <RouterLink class="button button--dark" :to="{ name: 'courses' }">前往我的授课</RouterLink>
  </section>
  <div v-else class="entry-flow">
    <section class="panel entry-picker">
      <div class="panel-heading section-heading">
        <div><h2>选择授课课程</h2><p>{{ courses.length }} 门课程可录入，点击选中后查看班级</p></div>
        <label class="search-field"><input v-model="query" type="search" aria-label="搜索授课课程" placeholder="课程名称或代码"></label>
        <button class="button button--soft" :aria-pressed="unfinished" @click="unfinished = !unfinished">{{ unfinished ? '查看全部' : '仅待完成' }}</button>
      </div>
      <p v-if="!matches.length" class="entry-hint">没有匹配课程。<button class="button button--text" @click="query = ''; unfinished = false">清除筛选</button></p>
      <ul v-else class="entry-list">
        <li v-for="course in matches" :key="course.id">
          <button type="button" class="entry-course" :class="{ 'is-active': String(course.id) === selectedCourse }"
                  :aria-pressed="String(course.id) === selectedCourse" @click="selectCourse(String(course.id))">
            <span class="entry-course-head">
              <strong>{{ course.name }}</strong>
              <span class="entry-tag" :class="courseState(course).tone">{{ courseState(course).label }}</span>
            </span>
            <small class="entry-course-sub">
              <span class="mono">{{ course.code }}</span> · {{ course.credits }} 学分 ·
              {{ course.category === 'ELECTIVE' ? '选修' : '必修' }}
            </small>
            <span class="entry-course-foot">
              <span>{{ course.studentCount }} 人</span>
              <span v-if="course.unentered" class="danger-text">未录入 {{ course.unentered }}</span>
              <span v-else class="muted">{{ course.studentCount ? '成绩齐全' : '暂无学生' }}</span>
            </span>
          </button>
        </li>
      </ul>
    </section>

    <section class="panel entry-detail">
      <div class="panel-heading section-heading">
        <div><h2>选择班级成绩册</h2><p>每门课按班级分别录入、暂存与最终确认</p></div>
        <span v-if="classes.length" class="badge">{{ classes.length }} 个班级</span>
      </div>
      <p v-if="!selectedCourse" class="entry-hint">请选择一门课程查看班级成绩册。</p>
      <RequestState v-else-if="detailResource.status.value !== 'ready' && detailResource.status.value !== 'idle'"
                    :status="detailResource.status.value" :message="detailResource.message.value" @retry="detailResource.reload" />
      <div v-else-if="detail" class="entry-classes">
        <dl class="entry-summary">
          <div><dt>课程</dt><dd class="mono">{{ detail.code }}</dd></div>
          <div><dt>学期</dt><dd>{{ detail.termName }}</dd></div>
          <div><dt>学分 / 性质</dt><dd>{{ detail.credits }} 学分 · {{ detail.category === 'ELECTIVE' ? '选修' : '必修' }}</dd></div>
          <div><dt>成员</dt><dd>{{ detail.studentCount }} 人 · 未录入 {{ detail.unentered }}</dd></div>
        </dl>
        <div v-if="classes.length" class="entry-class-grid">
          <RouterLink v-for="group in classes" :key="group.classId" class="entry-class"
                      :to="{ name: 'grades', params: { courseId: detail.id, classId: group.classId } }">
            <span class="entry-class-copy">
              <strong>{{ group.className }}</strong>
              <small>{{ group.studentCount }} 人 · {{ group.sheetStatus === 'CONFIRMED' ? '已确认，仅供查看' : '草稿，可继续录入' }}</small>
            </span>
            <i class="icon i-arrow-right" aria-hidden="true"></i>
          </RouterLink>
        </div>
        <p v-else class="entry-hint">该课程还没有班级分组，先在课程成员中按班加入学生。</p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.entry-picker .section-heading { flex-wrap: wrap; }
.entry-picker .search-field { max-width: 100%; }
.entry-picker [aria-pressed="true"].button { color:white; background:#21564d; }
.entry-flow { display: grid; gap: 14px; }
.entry-list { display: grid; grid-template-columns: repeat(auto-fill, minmax(228px, 1fr)); gap: 10px; padding: 2px 16px 18px; margin: 0; list-style: none; }
.entry-course { position: relative; display: grid; gap: 4px; width: 100%; padding: 12px 13px 11px 16px; border: 1px solid var(--glass-edge, var(--line)); border-radius: 14px; background: var(--glass-control, #fafbf8); box-shadow: var(--glass-inset, none); text-align: left; color: inherit; transition: background .15s ease, border-color .15s ease, transform .15s ease; }
.entry-course:hover { background: var(--glass-surface, #ffffffcc); transform: translateY(-1px); }
.entry-course.is-active { background: var(--glass-surface, #fff); border-color: #6f9a8f; box-shadow: 0 6px 18px #2b5a5218, inset 0 0 0 1px #ffffff; }
.entry-course.is-active::before { content: ""; position: absolute; left: 6px; top: 12px; bottom: 12px; width: 3px; border-radius: 2px; background: #4a7d6a; }
.entry-course-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; min-width: 0; }
.entry-course-head strong { font-size: 14px; font-weight: 640; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.entry-tag { flex: none; padding: 2px 7px; border-radius: 999px; font-size: 10px; line-height: 1.6; }
.entry-tag.is-done { color: #3f6b4a; background: #e5f1e2; }
.entry-tag.is-pending { color: #8a6120; background: #fbeed4; }
.entry-tag.is-draft { color: #5c6b57; background: #edf0e7; }
.entry-course-sub { color: var(--muted); font-size: 11px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.entry-course-foot { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-top: 2px; font-size: 11px; color: var(--muted); }
.entry-detail { align-self: start; }
.entry-summary { display: grid; grid-template-columns: repeat(auto-fit, minmax(132px, 1fr)); gap: 10px 18px; margin: 0 16px 14px; padding: 0 0 14px; border-bottom: 1px solid var(--line); }
.entry-summary dt { color: var(--muted); font-size: 11px; }
.entry-summary dd { margin: 2px 0 0; font-size: 13px; font-weight: 600; }
.entry-classes { padding-bottom: 4px; }
.entry-class-grid { display: grid; gap: 8px; padding: 0 16px 18px; }
.entry-class { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 12px 13px; border: 1px solid var(--glass-edge, var(--line)); border-radius: 13px; background: var(--glass-control, #fafbf8); transition: background .15s ease, border-color .15s ease; }
.entry-class:hover { background: var(--glass-surface, #fff); border-color: #8fae9f; }
.entry-class-copy { display: grid; gap: 2px; min-width: 0; }
.entry-class-copy strong { font-size: 13px; }
.entry-class-copy small { color: var(--muted); font-size: 11px; }
.entry-hint { padding: 2px 16px 20px; margin: 0; color: var(--muted); font-size: 13px; }
@media (max-width: 720px) { .entry-list { grid-template-columns: minmax(0, 1fr); } }
</style>
