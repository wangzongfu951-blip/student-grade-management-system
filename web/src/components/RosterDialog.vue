<script setup>
import { computed, nextTick, ref, useId, useTemplateRef } from 'vue'
import { api } from '../api'
import { useApiAction } from '../use-api-action'
import ActionDialog from './ActionDialog.vue'
import GlassSelect from './GlassSelect.vue'

const props = defineProps({
  operation: { type: String, required: true },
  record: { type: Object, default: null },
  classes: { type: Array, required: true },
  currentClass: { type: [String, Number], default: '' },
})
const emit = defineEmits(['saved', 'close'])
const { run, pending, message: errorMessage, fieldErrors: errors } = useApiAction()
const formId = useId()
const nameId = useId()
const numberId = useId()
const classIdInput = useId()
const name = ref(props.record?.name ?? '')
const number = ref(props.record?.studentNo ?? '')
const classId = ref(props.record ? props.record.classId ?? '' : props.currentClass)
const credential = ref(null)
const credentialBox = useTemplateRef('credential-box')

const classRecord = computed(() => ['create-class', 'rename-class', 'delete-class'].includes(props.operation))
const deletion = computed(() => props.operation === 'delete-class')
const studentCreation = computed(() => props.operation === 'create-student')
const classOptions = computed(() => [
  ...(studentCreation.value ? [] : [{ value: '', label: '待分班' }]),
  ...props.classes.map(group => ({ value: String(group.id), label: group.name, hint: group.studentCount != null ? `${group.studentCount} 人` : '' })),
])
const localError = ref('')
const titles = {
  'create-class': '新建班级',
  'rename-class': '重命名班级',
  'delete-class': '删除班级',
  'create-student': '添加学生',
  'edit-student': '修改学生资料',
}
const title = computed(() => credential.value ? '学生账号已创建' : titles[props.operation])
const description = computed(() => {
  if (credential.value) return '请将本次显示的初始登录凭据交给学生。'
  if (deletion.value) return '有在籍学生或已确认成绩的班级无法删除。'
  if (props.operation === 'edit-student') return '转班只影响当前班级，原课程分组、成绩和登录账号保持不变。'
  return ''
})

function sendRequest() {
  const body = { name: name.value.trim() }
  if (classRecord.value) {
    if (deletion.value) return api.delete(`/classes/${props.record.id}`)
    return props.record ? api.patch(`/classes/${props.record.id}`, body) : api.post('/classes', body)
  }
  body.studentNo = number.value.trim()
  if (studentCreation.value) return api.post(`/classes/${classId.value}/students`, body)
  body.classId = classId.value === '' ? null : classId.value
  return api.patch(`/students/${props.record.id}`, body)
}

async function save() {
  localError.value = ''
  if (!classRecord.value && studentCreation.value && classId.value === '') {
    localError.value = '请选择学生所在班级。'
    return
  }
  const response = await run(sendRequest)
  if (!response) return
  emit('saved', { operation: props.operation, id: props.record?.id })
  if (studentCreation.value) {
    credential.value = response.data.account
    await nextTick()
    credentialBox.value?.focus()
  } else {
    emit('close')
  }
}
</script>

<template>
  <ActionDialog :title="title" :description="description" :busy="pending" @close="emit('close')">
    <dl v-if="credential" ref="credential-box" class="credential-box" tabindex="-1">
      <div><dt>账号</dt><dd>{{ credential.username }}</dd></div>
      <div><dt>初始密码</dt><dd>{{ credential.initialPassword }}</dd></div>
    </dl>
    <form v-else :id="formId" class="roster-form" @submit.prevent="save">
      <p v-if="localError || errorMessage" class="form-alert" role="alert">
        <i class="icon i-warning-circle" aria-hidden="true"></i>{{ localError || errorMessage }}
      </p>
      <p v-if="deletion">确定删除“{{ record.name }}”？</p>
      <template v-else>
        <div v-if="!classRecord" class="field">
          <label :for="numberId">学号</label>
          <input :id="numberId" v-model="number" name="studentNo" autocomplete="off" required
                 minlength="4" maxlength="32" pattern="[A-Za-z0-9]{4,32}" autofocus
                 :aria-invalid="errors.studentNo ? 'true' : undefined"
                 :aria-describedby="errors.studentNo ? `${numberId}-error` : undefined">
          <small v-if="errors.studentNo" :id="`${numberId}-error`" class="danger-text">{{ errors.studentNo }}</small>
        </div>
        <div class="field">
          <label :for="nameId">{{ classRecord ? '班级名称' : '姓名' }}</label>
          <input :id="nameId" v-model="name" name="name" autocomplete="off" required maxlength="64" :autofocus="classRecord"
                 :aria-invalid="errors.name ? 'true' : undefined" :aria-describedby="errors.name ? `${nameId}-error` : undefined">
          <small v-if="errors.name" :id="`${nameId}-error`" class="danger-text">{{ errors.name }}</small>
        </div>
        <div v-if="!classRecord" class="field">
          <label :for="classIdInput">当前班级</label>
          <GlassSelect :id="classIdInput" v-model="classId" :options="classOptions" block
                       :invalid="Boolean(errors.classId)" placeholder="选择班级" aria-label="当前班级" />
          <small v-if="errors.classId" :id="`${classIdInput}-error`" class="danger-text">{{ errors.classId }}</small>
        </div>
      </template>
    </form>
    <template #footer="{ close }">
      <button v-if="credential" type="button" class="button button--dark" @click="close">完成</button>
      <template v-else>
        <button type="button" class="button button--soft" :autofocus="deletion" :disabled="pending" @click="close">取消</button>
        <button type="submit" :form="formId" class="button" :class="deletion ? 'button--danger' : 'button--dark'" :disabled="pending">
          {{ pending ? '处理中…' : deletion ? '确认删除' : '保存' }}
        </button>
      </template>
    </template>
  </ActionDialog>
</template>

<style scoped>
.roster-form { display: grid; gap: var(--gap); }
</style>
