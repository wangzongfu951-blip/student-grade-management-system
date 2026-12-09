import { api } from './api'

export async function downloadCsv(path, filename) {
  try {
    const response = await api.get(path, { responseType: 'blob', timeout: 30000 })
    const url = URL.createObjectURL(response.data)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = filename
    document.body.appendChild(anchor)
    anchor.click()
    anchor.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (error) {
    let message = error?.response?.status === 401 ? '登录已失效，请重新登录后再导出。' : '导出失败，请稍后重试。'
    if (error?.response?.data instanceof Blob) {
      try {
        const body = JSON.parse(await error.response.data.text())
        if (body.message) message = body.message
      } catch { /* 非 JSON 下载错误保留可读提示。 */ }
    }
    throw new Error(message)
  }
}
