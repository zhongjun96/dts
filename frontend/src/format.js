export function fmtTime(value) {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString('zh-CN', { hour12: false })
}

export function statusLabel(status) {
  return {
    DRAFT: '草稿',
    STARTING: '启动中',
    RUNNING: '运行中',
    STOPPING: '停止中',
    STOPPED: '已停止',
    FAILED: '失败',
  }[status] || status || '-'
}

export function statusTone(status) {
  return {
    DRAFT: '',
    STARTING: 'badge-blue',
    RUNNING: 'badge-green',
    STOPPING: 'badge-amber',
    STOPPED: '',
    FAILED: 'badge-red',
  }[status] || ''
}

export function runTone(status) {
  return {
    STARTING: 'badge-blue',
    RUNNING: 'badge-green',
    STOPPED: '',
    FAILED: 'badge-red',
  }[status] || ''
}

export function shortId(id) {
  return id ? `#${id}` : '-'
}
