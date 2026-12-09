import { ref, shallowRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api, apiMessage } from './api'
import { useSession } from './session'

export function useResource(path) {
  const router = useRouter()
  const session = useSession()
  const data = shallowRef(null)
  const status = ref('loading')
  const message = ref('')
  const retry = ref(0)

  watch([path, retry], async ([url], previous, onCleanup) => {
    data.value = null
    status.value = url ? 'loading' : 'idle'
    message.value = ''
    if (!url) return
    const controller = new AbortController()
    onCleanup(() => controller.abort())
    try {
      const response = await api.get(url, { signal: controller.signal })
      if (controller.signal.aborted) return
      data.value = response.data
      status.value = 'ready'
    } catch (error) {
      if (controller.signal.aborted) return
      const code = error.response?.status
      if (code === 401) {
        session.clear('会话已过期，请重新登录。')
        await router.replace({ name: 'login' })
        return
      }
      status.value = code === 403 ? 'forbidden' : code === 404 ? 'missing' : 'error'
      message.value = apiMessage(error, '暂时无法读取数据，请重试。')
    }
  }, { immediate: true })

  return { data, status, message, reload: () => { retry.value += 1 } }
}
