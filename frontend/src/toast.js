import { reactive } from 'vue'

export const toasts = reactive([])

let seq = 0

export function notify(message, type = 'info', timeout = 3200) {
  const id = ++seq
  toasts.push({ id, message, type })
  window.setTimeout(() => {
    const index = toasts.findIndex((t) => t.id === id)
    if (index >= 0) toasts.splice(index, 1)
  }, timeout)
}

export function notifyError(error) {
  notify(error?.message || String(error), 'error', 5000)
}
