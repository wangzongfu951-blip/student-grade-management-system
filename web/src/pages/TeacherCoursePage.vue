<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import CourseDialog from '../components/CourseDialog.vue'
import GlassSelect from '../components/GlassSelect.vue'
import RequestState from '../components/RequestState.vue'
import StatusBadge from '../components/StatusBadge.vue'
import { useResource } from '../use-resource'

const route = useRoute()
const selectedClass = ref('')
const dialog = ref(null)
const notice = ref('')
const { data: course, status, message, reload } = useResource(() => `/courses/${route.params.courseId}`)
const { data: members, status: membersStatus, message: membersMessage, reload: reloadMembers } = useResource(() => {
  if (!course.value || String(course.value.id) !== route.params.courseId) return null
  const filter = selectedClass.value ? `?classId=${encodeURIComponent(selectedClass.value)}` : ''
  return `/courses/${course.value.id}/students${filter}`
})
const { data: stats, status: statsStatus, message: statsMessage, reload: reloadStats } = useResource(() => {
  if (!course.value || String(course.value.id) !== route.params.courseId) return null
  return `/courses/${course.value.id}/stats`
})

watch(() => route.params.courseId, () => {
  selectedClass.value = ''
  notice.value = ''
  dialog.value = null
})

const labels = { DRAFT: '草稿', CONFIRMED: '已确认', NONE: '未开始' }
const zeroReasonLabels = { ABSENT: '旷课', LEAVE: '缺勤', EARLY_LEAVE: '早退', OTHER: '其他原因' }

function componentText(member) {
  return [['平时', member.regularScore], ['考勤', member.attendanceScore], ['期末', member.finalScore], ['其他', member.otherScore]]
    .filter(([, value]) => value !== null && value !== undefined)
    .map(([label, value]) => `${label} ${value}`).join(' · ')
}
const groupStats = computed(() => new Map((stats.value?.classes ?? []).map(group => [group.classId, group])))
const classOptions = computed(() => [
  { value: '', label: '全部班级' },
  ...((course.value?.classes ?? []).map(group => ({ value: String(group.classId), label: group.className }))),
])
const metrics = computed(() => course.value ? [
  ['课程人数', course.value.studentCount], ['未录入', course.value.unentered], ['不及格', course.value.failed]
] : [])

function open(operation, member = null) {
  notice.value = ''
  dialog.value = {
    operation,
    course: course.value,
    member,
    memberSheetStatus: member ? course.value.classes.find(group => group.classId === member.groupClassId)?.sheetStatus : undefined,
    currentClass: selectedClass.value,
  }
}

function saved({ operation, response }) {
  notice.value = {
    'edit-course': '课程信息已更新。',
    'course-notice': response && `课程通知已发送给 ${response.sent} 名学生。`,
    'single-add': response?.name && `已加入 ${response.name}。`,
    'batch-add': response && `按班加入完成：新增 ${response.added} 人，跳过 ${response.skipped} 人。`,
    remove: '已移出课程成员。',
  }[operation] ?? ''
  reload()
  // 成员变化会同时影响名单、课程汇总和分班统计，三者必须一起刷新。
  if (operation !== 'edit-course') {
    reloadMembers()
    reloadStats()
  }
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy">
      <nav class="breadcrumbs" aria-label="页面路径">
        <RouterLink :to="{ name: 'courses' }">我的授课</RouterLink>
        <i class="icon i-caret-right" aria-hidden="true"></i>
        <span>课程详情</span>
      </nav>
      <h1>{{ course?.name || '课程详情' }}</h1>
      <p v-if="course">{{ course.termName }} · <span class="mono">{{ course.code }}</span> · {{ course.credits }} 学分</p>
    </div>
    <div v-if="status === 'ready'" class="page-actions">
      <button type="button" class="button button--soft" @click="open('course-notice')"><i class="icon i-bell"></i>发布课程通知</button>
      <button type="button" class="button button--soft" @click="open('edit-course')">
        <i class="icon i-pencil-simple" aria-hidden="true"></i>编辑课程
      </button>
    </div>
  </div>
  <p v-if="notice" class="notice" role="status">{{ notice }}</p>
  <RequestState v-if="status !== 'ready'" :status="status" :message="message" @retry="reload" />
  <template v-else>
    <dl class="metric-strip">
      <div v-for="[label, value] in metrics" :key="label"><dt>{{ label }}</dt><dd>{{ value }}</dd></div>
    </dl>
    <div class="detail-grid">
      <section class="panel table-panel" aria-labelledby="member-title">
        <div class="panel-heading section-heading">
          <div>
            <h2 id="member-title">课程成员</h2>
            <p>按加入课程时的班级查询</p>
          </div>
          <div class="toolbar-actions">
            <button type="button" class="button button--soft" @click="open('single-add')">
              <i class="icon i-user-plus" aria-hidden="true"></i>单独加入
            </button>
            <button type="button" class="button button--dark" @click="open('batch-add')">
              <i class="icon i-users-three" aria-hidden="true"></i>按班加入
            </button>
          </div>
        </div>
        <div class="toolbar">
          <div v-if="course.classes.length" class="course-member-filter">
            <GlassSelect v-model="selectedClass" :options="classOptions" size="sm" aria-label="课程成员班级筛选" />
          </div>
          <span v-if="membersStatus === 'ready'" class="muted">{{ members.length }} 位成员</span>
        </div>
        <RequestState v-if="membersStatus !== 'ready'" :status="membersStatus" :message="membersMessage" @retry="reloadMembers" />
        <div v-else-if="members.length" class="table-wrap">
          <table>
            <caption class="sr-only">课程成员名单及成绩</caption>
            <thead><tr><th scope="col">学号</th><th scope="col">姓名</th><th scope="col">加入时班级</th><th scope="col">成绩构成</th><th scope="col">总成绩</th><th scope="col">操作</th></tr></thead>
            <tbody>
              <tr v-for="member in members" :key="member.studentId">
                <td class="mono">{{ member.studentNo }}</td><td><strong>{{ member.name }}</strong></td>
                <td>{{ member.groupClassName }}</td>
                <td class="component-summary">
                  <small v-if="componentText(member)">{{ componentText(member) }}</small>
                  <small v-else class="muted">未录入分项</small>
                  <small v-if="member.zeroReason" class="danger-text">0 分原因：{{ zeroReasonLabels[member.zeroReason] }}</small>
                </td>
                <td class="mono">{{ member.score ?? '未录入' }}</td>
                <td><button type="button" class="button button--text" :aria-label="`移出${member.name}（${member.studentNo}）`"
                            @click="open('remove', member)">移出</button></td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else class="problem-panel"><p>当前范围内没有课程成员。可按班加入，或按学号加入一位学生。</p></div>
      </section>
      <aside class="panel group-panel">
        <div class="panel-heading">
          <div><h2>班级成绩册</h2><p>选择班级录入或查看</p></div>
          <span class="panel-icon"><i class="icon i-notebook" aria-hidden="true"></i></span>
        </div>
        <ul v-if="course.classes.length" class="group-links web-plain-list">
          <li v-for="group in course.classes" :key="group.classId" class="course-group">
            <RouterLink class="group-link" :to="{ name: 'grades', params: { courseId: course.id, classId: group.classId } }">
              <span>
                <strong>{{ group.className }}</strong>
                <small>
                  {{ group.studentCount }} 人
                  <template v-if="groupStats.has(group.classId)">
                    · 未录入 {{ groupStats.get(group.classId).unentered }} · 不及格 {{ groupStats.get(group.classId).failed }}
                  </template>
                </small>
              </span>
              <StatusBadge :label="labels[group.sheetStatus]" :tone="group.sheetStatus === 'CONFIRMED' ? 'green' : 'neutral'" />
              <i class="icon i-caret-right" aria-hidden="true"></i>
            </RouterLink>
          </li>
        </ul>
        <p v-else class="muted web-empty-group">暂未有课程分组。</p>
        <div v-if="course.classes.length && statsStatus === 'error'" class="stats-error">
          <p class="form-alert" role="alert">{{ statsMessage }}</p>
          <button type="button" class="button button--text" @click="reloadStats">重试分班统计</button>
        </div>
      </aside>
    </div>
  </template>
<CourseDialog v-if="dialog" v-bind="dialog" @saved="saved" @close="dialog = null" />
</template>

<style scoped>
.notice, .stats-error { margin-bottom: var(--gap); }
.course-group + .course-group { border-top: 1px solid var(--line); }
.component-summary { min-width: 150px; }
.component-summary small { display: block; }
</style>
