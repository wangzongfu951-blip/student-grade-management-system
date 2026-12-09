<script setup>
import { computed, nextTick, ref, useId, useTemplateRef, watch } from 'vue'
import { api } from '../api'
import { useApiAction } from '../use-api-action'
import { useResource } from '../use-resource'
import ActionDialog from './ActionDialog.vue'
import GlassSelect from './GlassSelect.vue'
import RequestState from './RequestState.vue'

const props = defineProps({
  operation: { type: String, required: true },
  course: { type: Object, default: null },
  member: { type: Object, default: null },
  memberSheetStatus: { type: String, default: '' },
  currentClass: { type: [String, Number], default: '' },
})
const emit = defineEmits(['saved', 'close'])
const { run, pending, message, fieldErrors } = useApiAction()
const newCourse = props.operation === 'create-course'
const editCourse = props.operation === 'edit-course'
const batch = props.operation === 'batch-add'
const remove = props.operation === 'remove'
const courseNotice = props.operation === 'course-notice'
const formId = useId()
const codeId = useId()
const nameId = useId()
const numberId = useId()
const classIdInput = useId()
const courseCode = ref(props.course?.code ?? '')
const courseName = ref(props.course?.name ?? '')
const studentNo = ref('')
const classId = ref('')
const termId = ref(props.course?.termId ?? '')
const credits = ref(props.course?.credits ?? 3)
const category = ref(props.course?.category ?? 'REQUIRED')
const noticeTitle = ref('')
const noticeContent = ref('')
const batchResult = ref(null)
const resultSummary = useTemplateRef('result-summary')
const { data: classes, status, message: classError, reload } = useResource(() => batch ? '/classes' : null)
const { data: terms, status: termsStatus } = useResource(() => newCourse || editCourse ? '/terms' : null)

watch(classes, list => {
  if (list) classId.value = list.find(group => group.id === props.currentClass)?.id ?? list[0]?.id ?? ''
})
watch(terms, list => {
  if (list?.length && !termId.value) termId.value = (list.find(term => term.current) || list[0]).id
})

const locked = computed(() => remove && props.memberSheetStatus === 'CONFIRMED')
const termOptions = computed(() => (terms.value || []).map(term => ({
  value: String(term.id), label: term.name, hint: term.current ? '当前学期' : '',
})))
const classOptions = computed(() => (classes.value || []).map(group => ({
  value: String(group.id), label: group.name, hint: `${group.studentCount} 人`,
})))
const categoryOptions = [
  { value: 'REQUIRED', label: '必修', hint: '计入专业必修学分' },
  { value: 'ELECTIVE', label: '选修', hint: '计入选修学分' },
]
const localError = ref('')
const hasDraft = computed(() => remove && props.member.score != null && !locked.value)
const title = computed(() => {
  if (batchResult.value) return `新增 ${batchResult.value.added} 人，跳过 ${batchResult.value.skipped} 人`
  if (locked.value) return '无法移出成员'
  if (hasDraft.value) return '请先清空草稿成绩'
  if (remove) return `移出“${props.member.name}”？`
  return { 'create-course': '新建课程', 'edit-course': '编辑课程', 'single-add': '单独加入', 'batch-add': '按班加入', 'course-notice': '发布课程通知' }[props.operation]
})

const description = computed(() => {
  if (batchResult.value) return '按班加入结果'
  if (locked.value) return '该班成绩已确认，不能移出成员。'
  if (hasDraft.value) return `${props.member.name} 已有草稿成绩。清空并暂存后可移出。`
  if (remove) return '学生将从本课程、成绩册和统计中移出。'
  return ''
})

const summaryOnly = computed(() => locked.value || hasDraft.value || Boolean(batchResult.value))
const submitLabel = newCourse || editCourse ? '保存' : courseNotice ? '发送通知' : remove ? '移出成员' : '加入课程'
const skippedReasons = { ALREADY_ENROLLED: '已在本课程中', NO_CLASS: '未分班' }

function sendRequest() {
  if (newCourse || editCourse) {
    const body = { code: courseCode.value.trim(), name: courseName.value.trim(), termId: Number(termId.value), credits: Number(credits.value), category: category.value }
    return newCourse ? api.post('/courses', body) : api.patch(`/courses/${props.course.id}`, body)
  }
  if (courseNotice) return api.post(`/courses/${props.course.id}/notifications`, { title: noticeTitle.value.trim(), content: noticeContent.value.trim() })
  const members = `/courses/${props.course.id}/students`
  if (batch) return api.post(`${members}/batch-by-class`, { classId: classId.value })
  if (remove) return api.delete(`${members}/${props.member.studentId}`)
  return api.post(members, { studentNo: studentNo.value.trim() })
}

async function save() {
  localError.value = ''
  if ((newCourse || editCourse) && !termId.value) {
    localError.value = '请选择课程所属学期。'
    return
  }
  if (batch && !classId.value) {
    localError.value = '请选择要加入的班级。'
    return
  }
  const response = await run(sendRequest)
  if (!response) return
  emit('saved', { operation: props.operation, response: response.data })
  if (batch) {
    batchResult.value = response.data
    await nextTick()
    resultSummary.value?.focus()
  } else {
    emit('close')
  }
}
</script>

<template>
  <ActionDialog :title="title" :description="description" :busy="pending" @close="emit('close')">
    <div v-if="batchResult" ref="result-summary" tabindex="-1">
      <p v-if="!batchResult.total">该班暂无学生。</p>
      <ul v-else-if="batchResult.skippedStudents.length" class="dialog-list">
        <li v-for="student in batchResult.skippedStudents" :key="student.studentNo">
          <strong>{{ student.name }} <small class="mono">{{ student.studentNo }}</small></strong>
          <span>{{ skippedReasons[student.reason] ?? student.reason }}</span>
        </li>
      </ul>
    </div>
    <template v-else-if="!summaryOnly">
      <RequestState v-if="batch && status !== 'ready'" :status="status" :message="classError" @retry="reload" />
      <p v-else-if="batch && !classes.length">暂无班级。请先在班级与学生目录中创建班级。</p>
      <form v-else :id="formId" class="course-form" @submit.prevent="save">
        <p v-if="localError || message" class="form-alert" role="alert">
          <i class="icon i-warning-circle" aria-hidden="true"></i>{{ localError || message }}
        </p>
        <template v-if="newCourse || editCourse">
          <div class="field">
            <label :for="codeId">课程代码</label>
            <input :id="codeId" v-model="courseCode" autocomplete="off" autocapitalize="characters" spellcheck="false"
                   required minlength="2" maxlength="20" pattern="[A-Z0-9-]{2,20}" autofocus
                   :aria-invalid="fieldErrors.code ? 'true' : undefined" :aria-describedby="`${codeId}-help`">
            <small :id="`${codeId}-help`" :class="fieldErrors.code ? 'danger-text' : 'muted'">
              {{ fieldErrors.code || '2～20 位大写字母、数字或连字符' }}
            </small>
          </div>
          <div class="field">
            <label :for="`${formId}-term`">所属学期</label>
            <GlassSelect :id="`${formId}-term`" v-model="termId" :options="termOptions" block
                         :disabled="termsStatus !== 'ready'" aria-label="课程所属学期" />
          </div>
          <div class="field">
            <label :for="`${formId}-category`">课程性质</label>
            <GlassSelect :id="`${formId}-category`" v-model="category" :options="categoryOptions" block
                         aria-label="课程性质" />
          </div>
          <div class="field">
            <label :for="`${formId}-credits`">课程学分</label>
            <input :id="`${formId}-credits`" v-model.number="credits" type="number" min="0.5" max="20" step="0.5" required>
            <small class="muted">支持 0.5～20 学分，绩点按课程学分加权</small>
          </div>
          <div class="field">
            <label :for="nameId">课程名称</label>
            <input :id="nameId" v-model="courseName" autocomplete="off" required maxlength="128"
                   :aria-invalid="fieldErrors.name ? 'true' : undefined"
                   :aria-describedby="fieldErrors.name ? `${nameId}-error` : undefined">
            <small v-if="fieldErrors.name" :id="`${nameId}-error`" class="danger-text">{{ fieldErrors.name }}</small>
          </div>
        </template>
        <template v-else-if="courseNotice">
          <div class="field"><label :for="`${formId}-notice-title`">通知标题</label><input :id="`${formId}-notice-title`" v-model="noticeTitle" required maxlength="128" autofocus placeholder="例如：课程作业提交提醒"></div>
          <div class="field"><label :for="`${formId}-notice-content`">通知内容</label><textarea :id="`${formId}-notice-content`" v-model="noticeContent" class="notice-textarea" required maxlength="1000" rows="5" placeholder="填写时间、地点和具体要求"></textarea></div>
          <small class="muted">通知将发送给本课程全部有效成员，可在通知中心查看发送结果。</small>
        </template>
        <div v-else-if="batch" class="field">
          <label :for="classIdInput">选择班级</label>
          <GlassSelect :id="classIdInput" v-model="classId" :options="classOptions" block
                       :invalid="Boolean(fieldErrors.classId)" placeholder="选择班级" aria-label="选择班级" />
          <small v-if="fieldErrors.classId" :id="`${classIdInput}-error`" class="danger-text">{{ fieldErrors.classId }}</small>
        </div>
        <div v-else-if="!remove" class="field">
          <label :for="numberId">学生学号</label>
          <input :id="numberId" v-model="studentNo" autocomplete="off" required maxlength="32" autofocus
                 :aria-invalid="fieldErrors.studentNo ? 'true' : undefined"
                 :aria-describedby="fieldErrors.studentNo ? `${numberId}-error` : undefined">
          <small v-if="fieldErrors.studentNo" :id="`${numberId}-error`" class="danger-text">{{ fieldErrors.studentNo }}</small>
        </div>
      </form>
    </template>
    <template #footer="{ close }">
      <button v-if="summaryOnly" type="button" class="button" :class="hasDraft ? 'button--soft' : 'button--dark'" @click="close">
        {{ hasDraft ? '关闭' : '完成' }}
      </button>
      <template v-else>
        <button type="button" class="button button--soft" :autofocus="remove" :disabled="pending" @click="close">取消</button>
        <button v-if="!batch || (status === 'ready' && classes.length)" type="submit" :form="formId"
                class="button" :class="remove ? 'button--danger' : 'button--dark'" :disabled="pending">
          {{ pending ? '处理中…' : submitLabel }}
        </button>
      </template>
      <RouterLink v-if="hasDraft" class="button button--dark" :to="{ name: 'grades', params: { courseId: course.id, classId: member.groupClassId } }">
        去成绩册
      </RouterLink>
    </template>
  </ActionDialog>
</template>

<style scoped>
.course-form { display: grid; gap: var(--gap); }
.notice-textarea { width: 100%; resize: vertical; min-height: 120px; padding: 10px; border: 1px solid var(--glass-edge, var(--line)); border-radius: 10px; background: var(--glass-control, #fff); color: var(--ink); font: inherit; }
</style>
