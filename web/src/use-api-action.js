import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { apiMessage } from './api'
import { useSession } from './session'

export function useApiAction() {
  const router = useRouter()
  const session = useSession()
  const pending = ref(false)
  const message = ref('')
  const details = ref([])
  const code = ref('')
  const fieldErrors = computed(() => code.value === 'VALIDATION_FAILED'
    ? Object.fromEntries(details.value.filter(detail => detail.field && detail.reason).map(detail => [detail.field, detail.reason]))
    : {})

  async function run(send) {
    if (pending.value) return null
    pending.value = true
    message.value = ''
    details.value = []
    code.value = ''
    try {
      return await send()
    } catch (error) {
      if (error.response?.status === 401) {
        session.clear('会话已过期，请重新登录。')
        await router.replace({ name: 'login' })
      } else {
        code.value = error.response?.data?.code ?? ''
        message.value = apiMessage(error, '暂时无法完成操作，请重试。')
        const responseDetails = error.response?.data?.details
        details.value = Array.isArray(responseDetails) ? responseDetails : []
      }
      return null
    } finally {
      pending.value = false
    }
  }

  return { run, pending, message, fieldErrors }
}
