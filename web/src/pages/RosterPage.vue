<script setup>
import { computed, ref, watch } from 'vue'
import GlassSelect from '../components/GlassSelect.vue'
import RequestState from '../components/RequestState.vue'
import RosterDialog from '../components/RosterDialog.vue'
import { useResource } from '../use-resource'

const tabs = [['classes', '班级'], ['students', '学生']]
const tab = ref('classes')
const keywordInput = ref('')
const classInput = ref('')
const filters = ref({ keyword: '', classId: '', page: 1 })
const dialog = ref(null)
const notice = ref('')
const pageSize = 20
const { data: classes, status: classStatus, message: classError, reload: reloadClasses } = useResource(() => '/classes')
const { data: students, status: studentStatus, message: studentError, reload: reloadStudents } = useResource(() => {
  if (tab.value !== 'students') return null
  const { keyword, classId, page } = filters.value
  const query = new URLSearchParams({ page, size: pageSize })
  if (keyword) query.set('keyword', keyword)
  if (classId) query.set('classId', classId)
  return `/students?${query}`
})
const filtered = computed(() => Boolean(filters.value.keyword || filters.value.classId))
const classOptions = computed(() => [
  { value: '', label: '全部班级' },
  ...((classes.value || []).map(group => ({ value: String(group.id), label: group.name, hint: `${group.studentCount} 人` }))),
])
const totalPages = computed(() => Math.max(1, Math.ceil((students.value?.total ?? 0) / pageSize)))

// 学生转出或筛选后回到仍有记录的最后一页。
watch(students, data => {
  if (data && filters.value.page > totalPages.value) {
    filters.value = { ...filters.value, page: totalPages.value }
  }
})

function search() {
  const next = { keyword: keywordInput.value.trim(), classId: classInput.value, page: 1 }
  const current = filters.value
  if (current.keyword === next.keyword && current.classId === next.classId && current.page === 1) reloadStudents()
  else filters.value = next
}

function resetSearch(classId = '') {
  keywordInput.value = ''
  classInput.value = classId
  search()
}

function showClass(group) {
  resetSearch(group.id)
  tab.value = 'students'
}

function changePage(page) {
  filters.value = { ...filters.value, page }
}

function open(operation, record = null) {
  notice.value = ''
  dialog.value = { operation, record }
}

function saved({ operation, id }) {
  const notices = {
    'create-class': '班级已创建。',
    'rename-class': '班级名称已更新。',
    'delete-class': '班级已删除。',
    'edit-student': '学生资料已更新。',
  }
  notice.value = notices[operation] ?? ''
  if (operation === 'delete-class' && (filters.value.classId === id || classInput.value === id)) resetSearch()
  reloadClasses()
  if (tab.value === 'students') reloadStudents()
}
</script>

<template>
  <div class="page-head">
    <div class="page-head-copy">
      <h1>班级与学生</h1>
      <p>维护教师共享的班级与学生目录。</p>
    </div>
    <div v-if="classStatus === 'ready'" class="page-actions">
      <button v-if="tab === 'classes'" type="button" class="button button--dark" @click="open('create-class')">
        <i class="icon i-plus" aria-hidden="true"></i>新建班级
      </button>
      <button v-else-if="classes.length" type="button" class="button button--dark" @click="open('create-student')">
        <i class="icon i-user-plus" aria-hidden="true"></i>添加学生
      </button>
    </div>
  </div>
  <div class="segmented" role="group" aria-label="目录类别">
    <button v-for="[key, label] in tabs" :key="key" type="button" :aria-pressed="key === tab" @click="tab = key">
      {{ label }}
    </button>
  </div>
  <p v-if="notice" class="roster-notice" role="status">{{ notice }}</p>
  <RequestState v-if="classStatus !== 'ready'" :status="classStatus" :message="classError" @retry="reloadClasses" />
  <section v-else-if="tab === 'classes'" class="panel table-panel" aria-label="班级目录">
    <div v-if="classes.length" class="table-wrap">
      <table>
        <caption class="sr-only">班级目录</caption>
        <thead><tr><th scope="col">班级</th><th scope="col">当前学生</th><th scope="col">操作</th></tr></thead>
        <tbody>
          <tr v-for="group in classes" :key="group.id">
            <td><span class="table-name"><i class="icon i-users-three" aria-hidden="true"></i><strong>{{ group.name }}</strong></span></td>
            <td class="mono">{{ group.studentCount }} 人</td>
            <td>
              <div class="table-actions">
                <button type="button" class="button button--text" :aria-label="`查看${group.name}的学生`" @click="showClass(group)">查看学生</button>
                <button type="button" class="button button--text" :aria-label="`重命名${group.name}`" @click="open('rename-class', group)">改名</button>
                <button type="button" class="button button--text danger-text" :aria-label="`删除${group.name}`" @click="open('delete-class', group)">删除</button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <div v-else class="problem-panel">
      <h2>还没有班级</h2>
      <p>新建班级后可添加学生。</p>
    </div>
  </section>
  <section v-else class="panel table-panel" aria-label="学生目录">
    <form class="toolbar" @submit.prevent="search">
      <label class="search-field">
        <i class="icon i-magnifying-glass" aria-hidden="true"></i>
        <input v-model="keywordInput" type="search" aria-label="搜索姓名或学号" placeholder="搜索姓名或学号">
      </label>
      <div class="roster-class-filter">
        <span class="sr-only">当前班级</span>
        <GlassSelect v-model="classInput" :options="classOptions" size="sm" aria-label="当前班级" />
      </div>
      <button type="submit" class="button button--soft">查询</button>
      <button v-if="filtered || keywordInput || classInput" type="button" class="button button--text" @click="resetSearch()">重置</button>
    </form>
    <RequestState v-if="studentStatus !== 'ready'" :status="studentStatus" :message="studentError" @retry="reloadStudents" />
    <template v-else-if="students.items.length">
      <div class="table-wrap">
        <table>
          <caption class="sr-only">学生目录</caption>
          <thead><tr><th scope="col">学号</th><th scope="col">姓名</th><th scope="col">当前班级</th><th scope="col">操作</th></tr></thead>
          <tbody>
            <tr v-for="student in students.items" :key="student.id">
              <td class="mono">{{ student.studentNo }}</td>
              <td><strong>{{ student.name }}</strong></td>
              <td>{{ student.className ?? '待分班' }}</td>
              <td><button type="button" class="button button--text" :aria-label="`修改${student.name}（${student.studentNo}）的资料`"
                          @click="open('edit-student', student)">修改资料</button></td>
            </tr>
          </tbody>
        </table>
      </div>
      <nav v-if="totalPages > 1" class="toolbar roster-pagination" aria-label="学生目录分页">
        <span class="muted">共 {{ students.total }} 名学生，第 {{ filters.page }} / {{ totalPages }} 页</span>
        <button type="button" class="button button--soft" :disabled="filters.page === 1"
                @click="changePage(filters.page - 1)">上一页</button>
        <button type="button" class="button button--soft" :disabled="filters.page === totalPages"
                @click="changePage(filters.page + 1)">下一页</button>
      </nav>
    </template>
    <div v-else class="problem-panel">
      <h2>{{ filtered ? '未找到学生' : '还没有学生' }}</h2>
      <p>{{ filtered ? '调整学号、姓名或班级后再试。' : '在班级中添加学生后可查询。' }}</p>
      <button v-if="filtered" type="button" class="button button--soft" @click="resetSearch()">查看全部学生</button>
      <button v-else-if="!classes.length" type="button" class="button button--soft" @click="open('create-class')">新建班级</button>
    </div>
  </section>
  <RosterDialog v-if="dialog" v-bind="dialog" :classes="classes ?? []" :current-class="filters.classId"
                @close="dialog = null" @saved="saved" />
</template>

<style scoped>
.roster-pagination { justify-content: flex-end; }
.roster-notice { margin-bottom: var(--gap); color: var(--ink); }
</style>
