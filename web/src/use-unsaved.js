import { onBeforeUnmount, onMounted } from 'vue'

// 在全局会话守卫发起请求之前判断。同一路由切班、浏览器后退、退出均走同一入口。
let check = () => true
export const canNavigate = () => check()

export function useUnsaved(changed, busy, message) {
  const allow = () => !busy.value && (!changed.value || window.confirm(message))
  function unload(event) {
    if (!changed.value && !busy.value) return
    event.preventDefault()
    event.returnValue = ''
  }
  onMounted(() => {
    check = allow
    window.addEventListener('beforeunload', unload)
  })
  onBeforeUnmount(() => {
    if (check === allow) check = () => true
    window.removeEventListener('beforeunload', unload)
  })
}
