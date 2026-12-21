import { createRouter, createWebHashHistory } from 'vue-router'
import { homeRoute, useSession } from './session'
import { canNavigate } from './use-unsaved'
import LoginPage from './pages/LoginPage.vue'

const routes = [
  { path: '/', redirect: { name: 'teacher-dashboard' } },
  { path: '/login', name: 'login', component: LoginPage, meta: { title: '登录' } },
  { path: '/teacher/dashboard', name: 'teacher-dashboard', component: () => import('./pages/TeacherDashboardPage.vue'), meta: { role: 'TEACHER', title: '教学总览' } },
  { path: '/courses', name: 'courses', component: () => import('./pages/TeacherCoursesPage.vue'), meta: { role: 'TEACHER', title: '我的授课' } },
  { path: '/grade-entry', name: 'grade-entry', component: () => import('./pages/TeacherGradeEntryPage.vue'), meta: { role: 'TEACHER', title: '成绩录入' } },
  { path: '/appeals', name: 'appeals', component: () => import('./pages/TeacherAppealsPage.vue'), meta: { role: 'TEACHER', title: '成绩异议' } },
  { path: '/courses/:courseId(\\d+)', name: 'course', component: () => import('./pages/TeacherCoursePage.vue'), meta: { role: 'TEACHER', title: '课程详情' } },
  { path: '/courses/:courseId(\\d+)/sheets/:classId(\\d+)', name: 'grades', component: () => import('./pages/GradeSheetPage.vue'), meta: { role: 'TEACHER', title: '成绩录入' } },
  { path: '/analytics', name: 'analytics', component: () => import('./pages/TeacherAnalyticsPage.vue'), meta: { role: 'TEACHER', title: '成绩分析中心' } },
  { path: '/roster', name: 'roster', component: () => import('./pages/RosterPage.vue'), meta: { role: 'TEACHER', title: '班级与学生' } },
  { path: '/audit', name: 'audit', component: () => import('./pages/TeacherAuditPage.vue'), meta: { role: 'TEACHER', title: '操作留痕' } },
  { path: '/notifications', name: 'notifications', component: () => import('./pages/NotificationsPage.vue'), meta: { roles: ['TEACHER', 'STUDENT'], title: '通知中心' } },
  { path: '/profile', name: 'profile', component: () => import('./pages/ProfilePage.vue'), meta: { roles: ['TEACHER', 'STUDENT'], title: '个人资料' } },
  { path: '/student/dashboard', name: 'student-dashboard', component: () => import('./pages/StudentDashboardPage.vue'), meta: { role: 'STUDENT', title: '学习总览' } },
  { path: '/student/courses', name: 'student-courses', component: () => import('./pages/StudentCoursesPage.vue'), meta: { role: 'STUDENT', title: '我的成绩' } },
  { path: '/student/courses/:courseId(\\d+)', name: 'student-grade', component: () => import('./pages/StudentCoursesPage.vue'), meta: { role: 'STUDENT', title: '我的成绩' } },
  { path: '/:pathMatch(.*)*', redirect: { name: 'teacher-dashboard' } },
]

export const router = createRouter({ history: createWebHashHistory(), routes, scrollBehavior: () => ({ top: 0 }) })

router.beforeEach(async to => {
  if (useSession().status === 'authenticated' && !canNavigate()) return false
  if (!to.meta.role && !to.meta.roles) return true
  // 即使浏览器回到旧的路由，也重新确认身份再加载课程。
  const session = useSession()
  const status = await session.verify()
  if (status === 'anonymous') return { name: 'login', replace: true }
  if (status === 'authenticated' && to.meta.role && to.meta.role !== session.user.role
      || status === 'authenticated' && to.meta.roles && !to.meta.roles.includes(session.user.role)) {
    return { name: homeRoute(session.user), replace: true }
  }
  return true
})

router.afterEach(to => {
  document.title = `${to.meta.title || '工作台'} · 高校成绩管理`
})
