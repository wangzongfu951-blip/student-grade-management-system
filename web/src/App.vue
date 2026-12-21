<script setup>
import { ElConfigProvider } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { computed, provide, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { canNavigate } from './use-unsaved'
import RequestState from './components/RequestState.vue'
import { homeRoute, useSession } from './session'
import { useResource } from './use-resource'

const session = useSession()
const router = useRouter()
const route = useRoute()
const menuOpen = ref(false)
function closeMenu(event) {
  if (event.key === 'Escape' && menuOpen.value) {
    menuOpen.value = false
    document.querySelector('.mobile-menu')?.focus()
  }
}
const logoutMessage = ref('')
const showWorkspace = computed(() => Boolean(session.user) && (route.meta.roles?.includes(session.user.role) || session.user.role === route.meta.role))
const teacher = computed(() => session.user?.role === 'TEACHER')
const brandRoute = computed(() => ({ name: showWorkspace.value ? homeRoute(session.user) : 'login' }))
const notificationResource = useResource(() => showWorkspace.value ? '/notifications' : null)
provide('refreshNotifications', notificationResource.reload)
const unreadNotifications = computed(() => (notificationResource.data.value || []).filter(item => !item.readAt).length)

watch(() => route.fullPath, () => {
  menuOpen.value = false
  logoutMessage.value = ''
  if (showWorkspace.value) notificationResource.reload()
})

function skipToContent() {
  document.getElementById('main-content')?.focus()
}

async function refreshSession() {
  const status = await session.verify()
  if (status === 'anonymous') await router.replace({ name: 'login' })
  const allowed = route.meta.roles?.includes(session.user?.role) || session.user?.role === route.meta.role
  if (status === 'authenticated' && !allowed) await router.replace({ name: homeRoute(session.user) })
}

async function logout() {
  if (!canNavigate()) return
  logoutMessage.value = ''
  try {
    await session.logout()
    await router.replace({ name: 'login' })
  } catch {
    await refreshSession()
    logoutMessage.value = '退出失败，请重试。'
  }
}

function beforePageCache() {
  // 在浏览器保存浏览历史快照前先遮住受保护内容。
  if (route.meta.role || route.meta.roles) document.body.classList.add('private-page-suspended')
}

async function afterPageCache(event) {
  if (event.persisted && (route.meta.role || route.meta.roles)) await refreshSession()
  document.body.classList.remove('private-page-suspended')
}

onMounted(() => {
  window.addEventListener('keydown', closeMenu)
  window.addEventListener('pagehide', beforePageCache)
  window.addEventListener('pageshow', afterPageCache)
})
onBeforeUnmount(() => {
  window.removeEventListener('keydown', closeMenu)
  window.removeEventListener('pagehide', beforePageCache)
  window.removeEventListener('pageshow', afterPageCache)
})
</script>

<template>
  <ElConfigProvider :locale="zhCn">
    <a class="skip-link" href="#main-content" @click.prevent="skipToContent">跳到主要内容</a>
    <header class="topbar">
      <div class="topbar-start">
        <button v-if="showWorkspace" class="icon-button mobile-menu" type="button" aria-controls="sidebar"
                :aria-expanded="menuOpen" :aria-label="menuOpen ? '收起导航' : '展开导航'" @click="menuOpen = !menuOpen">
          <i class="icon i-list" aria-hidden="true"></i>
        </button>
        <RouterLink class="workspace-link" :to="brandRoute">
          <span class="brand-icon"><i class="icon i-graduation-cap" aria-hidden="true"></i></span>
          <span>高校成绩管理</span>
        </RouterLink>
      </div>
      <div v-if="showWorkspace" class="topbar-end">
        <RouterLink class="inbox-link" :to="{ name: 'notifications' }" aria-label="查看通知">
          <i class="icon i-bell" aria-hidden="true"></i>
          <span>{{ unreadNotifications ? unreadNotifications + ' 条未读' : '通知' }}</span>
        </RouterLink>
        <span class="role-chip">{{ teacher ? '教师' : '学生' }} · {{ session.user.displayName }}</span>
      </div>
    </header>

    <RouterView v-if="route.name === 'login'" />
    <div v-else-if="showWorkspace" :key="session.user.id" class="workspace" :class="{ 'workspace--student': !teacher }">
      <aside id="sidebar" class="sidebar" :class="{ 'sidebar--open': menuOpen }">
        <div class="sidebar-title">{{ teacher ? '教师工作台' : '学生空间' }}</div>
        <nav class="sidebar-links" aria-label="主要导航">
          <template v-if="teacher">
            <RouterLink class="nav-item" :class="{ active: route.name === 'teacher-dashboard' }" :to="{ name: 'teacher-dashboard' }">
              <i class="icon i-squares-four" aria-hidden="true"></i><span>教学总览</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: ['courses', 'course'].includes(route.name) }" :to="{ name: 'courses' }">
              <i class="icon i-book-open" aria-hidden="true"></i><span>我的授课</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: ['grade-entry', 'grades'].includes(route.name) }" :to="{ name: 'grade-entry' }">
              <i class="icon i-note-pencil" aria-hidden="true"></i><span>成绩录入</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: route.name === 'analytics' }" :to="{ name: 'analytics' }">
              <i class="icon i-chart-bar" aria-hidden="true"></i><span>成绩分析</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: route.name === 'appeals' }" :to="{ name: 'appeals' }">
              <i class="icon i-notebook" aria-hidden="true"></i><span>成绩异议</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: route.name === 'roster' }" :to="{ name: 'roster' }">
              <i class="icon i-users" aria-hidden="true"></i><span>班级与学生</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: route.name === 'audit' }" :to="{ name: 'audit' }">
              <i class="icon i-list-checks" aria-hidden="true"></i><span>操作留痕</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: route.name === 'notifications' }" :to="{ name: 'notifications' }">
              <i class="icon i-bell" aria-hidden="true"></i><span>通知中心</span><b v-if="unreadNotifications" class="nav-count">{{ unreadNotifications }}</b>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: route.name === 'profile' }" :to="{ name: 'profile' }">
              <i class="icon i-student" aria-hidden="true"></i><span>个人资料</span>
            </RouterLink>
          </template>
          <template v-else>
            <RouterLink class="nav-item" :class="{ active: route.name === 'student-dashboard' }" :to="{ name: 'student-dashboard' }">
              <i class="icon i-squares-four" aria-hidden="true"></i><span>学习总览</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: ['student-courses', 'student-grade'].includes(route.name) }" :to="{ name: 'student-courses' }">
              <i class="icon i-list-checks" aria-hidden="true"></i><span>课程与成绩</span>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: route.name === 'notifications' }" :to="{ name: 'notifications' }">
              <i class="icon i-bell" aria-hidden="true"></i><span>通知中心</span><b v-if="unreadNotifications" class="nav-count">{{ unreadNotifications }}</b>
            </RouterLink>
            <RouterLink class="nav-item" :class="{ active: route.name === 'profile' }" :to="{ name: 'profile' }">
              <i class="icon i-student" aria-hidden="true"></i><span>个人资料</span>
            </RouterLink>
          </template>
        </nav>
        <div class="profile">
          <span class="avatar" aria-hidden="true">{{ session.user.displayName.slice(0, 1) }}</span>
          <span class="profile-copy"><strong>{{ session.user.displayName }}</strong><small>{{ teacher ? '教师' : '学生' }}</small></span>
          <button type="button" class="icon-button" aria-label="退出登录" title="退出登录" :disabled="session.busy" @click="logout">
            <i class="icon i-sign-out" aria-hidden="true"></i>
          </button>
        </div>
      </aside>
      <button v-if="menuOpen" type="button" class="menu-backdrop" aria-label="关闭导航" @click="menuOpen = false"></button>
      <main id="main-content" class="main-content" tabindex="-1">
        <p v-if="logoutMessage" class="form-alert logout-notice" role="alert">{{ logoutMessage }}</p>
        <!-- 会话校验期间遮住页面数据；侧栏保持位置。 -->
        <RouterView v-if="session.status === 'authenticated'" />
        <RequestState v-else status="loading" />
      </main>
    </div>
    <main v-else id="main-content" class="login-layout" tabindex="-1">
      <RequestState :status="session.status === 'error' ? 'error' : 'loading'"
                    message="暂时无法验证登录，请重试。" @retry="refreshSession" />
    </main>
  </ElConfigProvider>
</template>
