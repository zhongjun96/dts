<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api'
import { notify, notifyError } from '../toast'
import { fmtTime, runTone, statusLabel, statusTone } from '../format'

const route = useRoute()
const router = useRouter()
const loading = ref(true)
const task = ref(null)
const runs = ref([])
const ddl = ref([])
const tab = ref('overview')
const yaml = ref('')
const yamlLoading = ref(false)
const progress = ref(null)
let progressTimer = null
const appendOpen = ref(false)
const appendText = ref('')
const appendTargetDb = ref('')
const appendStatus = ref(null)
let appendTimer = null
const datasources = ref([])
const isMysqlTarget = computed(() => {
  if (!task.value) return false
  return datasources.value.find((d) => d.id === task.value.targetId)?.type === 'MYSQL'
})

const id = computed(() => route.params.id)

async function load() {
  loading.value = true
  try {
    const [t, r, d, ds] = await Promise.all([
      api.task(id.value), api.taskRuns(id.value), api.taskDdl(id.value), api.datasources(),
    ])
    task.value = t
    runs.value = r
    ddl.value = d
    datasources.value = ds
  } catch (e) {
    notifyError(e)
  } finally {
    loading.value = false
  }
}

async function loadYaml() {
  yamlLoading.value = true
  try {
    yaml.value = await api.taskYaml(id.value)
  } catch (e) {
    notifyError(e)
  } finally {
    yamlLoading.value = false
  }
}

async function start() {
  if (appendStatus.value?.status === 'RUNNING') {
    notify('追加表流程进行中，请等待完成或先取消', 'error')
    return
  }
  if (task.value?.rebuildTargetTable && !window.confirm(`启动会删除目标端已存在的映射表并重建（共 ${task.value.tableMappings.length} 张），数据会清空，继续？`)) return
  try {
    task.value = await api.startTask(id.value)
    notify('任务已启动', 'success')
    await load()
    await loadProgress()
    startPolling()
  } catch (e) {
    notifyError(e)
    await load()
  }
}

async function stop() {
  try {
    task.value = await api.stopTask(id.value)
    notify('任务已停止', 'success')
    stopPolling()
    await load()
    await loadProgress()
  } catch (e) {
    notifyError(e)
  }
}

async function loadProgress() {
  if (task.value && task.value.status !== 'RUNNING') {
    progress.value = null
    return
  }
  try {
    progress.value = await api.taskProgress(id.value)
  } catch (e) {
    progress.value = null
  }
}

function startPolling() {
  stopPolling()
  progressTimer = setInterval(loadProgress, 3000)
}

function stopPolling() {
  if (progressTimer) {
    clearInterval(progressTimer)
    progressTimer = null
  }
}

function fmtNum(value) {
  return value == null ? '-' : Number(value).toLocaleString('zh-CN')
}

function phaseLabel(phase) {
  return { SNAPSHOT: '全量中', INCREMENTAL: '增量中', WAITING: '等待数据' }[phase] || phase || '-'
}

function openAppend() {
  appendTargetDb.value = task.value?.tableMappings?.[0]?.targetDatabase || ''
  appendText.value = ''
  appendOpen.value = true
}

async function submitAppend() {
  const lines = appendText.value.split('\n').map((line) => line.trim()).filter(Boolean)
  if (!lines.length) {
    notify('请填写要追加的表', 'error')
    return
  }
  const sourceDb = task.value?.tableMappings?.[0]?.sourceDatabase || ''
  const targetDb = appendTargetDb.value.trim()
  if (!targetDb) {
    notify('请填写目标库', 'error')
    return
  }
  const mappings = []
  for (const line of lines) {
    const [table, key] = line.split(',').map((part) => part.trim())
    if (!table) continue
    const base = table.includes('.') ? table.substring(table.lastIndexOf('.') + 1) : table
    mappings.push({
      sourceDatabase: sourceDb,
      sourceTable: table,
      targetDatabase: targetDb,
      targetTable: base,
      filterCondition: null,
      keyColumns: key || null,
      enabled: true,
    })
  }
  if (!mappings.length) {
    notify('没有解析到有效的表', 'error')
    return
  }
  try {
    appendStatus.value = await api.appendTables(id.value, { tableMappings: mappings })
    appendOpen.value = false
    notify('追加流程已启动', 'success')
    startAppendPolling()
  } catch (e) {
    notifyError(e)
  }
}

async function loadAppendStatus() {
  try {
    const value = await api.appendStatus(id.value)
    appendStatus.value = value
    if (value?.status !== 'RUNNING') {
      stopAppendPolling()
      if (value?.status === 'SUCCEEDED') {
        await load()
      }
    }
  } catch (e) {
    // 忽略状态读取失败，下一次轮询继续
  }
}

function startAppendPolling() {
  stopAppendPolling()
  appendTimer = setInterval(loadAppendStatus, 5000)
}

function stopAppendPolling() {
  if (appendTimer) {
    clearInterval(appendTimer)
    appendTimer = null
  }
}

async function cancelAppend() {
  try {
    appendStatus.value = await api.cancelAppend(id.value)
    stopAppendPolling()
    notify('追加流程已取消', 'success')
  } catch (e) {
    notifyError(e)
  }
}

async function copyYaml() {
  try {
    await navigator.clipboard.writeText(yaml.value)
    notify('作业配置已复制', 'success')
  } catch (e) {
    notifyError(e)
  }
}

function ddlHint(value) {
  return {
    TRY_EVOLVE: '推荐：尽量执行 DDL，目标端不支持时容忍并继续。',
    EVOLVE: '严格：所有 DDL 必须成功，否则任务失败。',
    LENIENT: '尽量兼容：不支持的 DDL 转成兼容操作，默认忽略 truncate/drop table。',
    IGNORE: '忽略所有 DDL，只同步数据。',
  }[value] || ''
}

function setTab(name) {
  tab.value = name
  if (name === 'yaml' && !yaml.value) loadYaml()
}

onMounted(async () => {
  await load()
  await loadProgress()
  await loadAppendStatus()
  if (task.value?.status === 'RUNNING') startPolling()
  if (appendStatus.value?.status === 'RUNNING') startAppendPolling()
})

onUnmounted(() => {
  stopPolling()
  stopAppendPolling()
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <button class="btn btn-sm btn-ghost" @click="router.push('/tasks')">← 返回任务列表</button>
        <h2 style="margin-top: 10px">{{ task?.name || '任务详情' }}</h2>
        <p v-if="task">
          <span class="badge" :class="statusTone(task.status)">{{ statusLabel(task.status) }}</span>
          <span class="muted" style="margin-left: 8px">#{{ task.id }} · {{ task.sourceName }} → {{ task.targetName }}</span>
        </p>
      </div>
      <div v-if="task" class="toolbar">
        <button v-if="!isMysqlTarget && appendStatus?.status !== 'RUNNING'" class="btn" @click="openAppend">追加表</button>
        <button v-else-if="appendStatus?.status === 'RUNNING'" class="btn" @click="cancelAppend">取消追加</button>
        <button v-if="task.status !== 'RUNNING'" class="btn btn-primary" @click="start">启动</button>
        <button v-else class="btn" @click="stop">停止</button>
        <button class="btn" @click="load">刷新</button>
      </div>
    </div>

    <div v-if="loading" class="card empty"><div class="spinner" style="margin: 0 auto"></div></div>

    <template v-else-if="task">
      <div class="grid grid-4">
        <div class="card"><div class="stat-label">启动方式</div><div class="stat-value" style="font-size: 20px">{{ task.startupMode }}</div></div>
        <div class="card"><div class="stat-label">表映射</div><div class="stat-value">{{ task.tableMappings.length }}</div></div>
        <div class="card"><div class="stat-label">并行度</div><div class="stat-value">{{ task.parallelism }}</div></div>
        <div class="card"><div class="stat-label">Checkpoint</div><div class="stat-value" style="font-size: 20px">{{ task.checkpointIntervalMs }} ms</div></div>
      </div>

      <div v-if="progress && (task.status === 'RUNNING' || progress.flinkState || progress.snapshotRecords)" class="card">
        <div class="card-head">
          <div class="section-title" style="margin: 0">运行进度</div>
          <div class="toolbar">
            <span class="badge" :class="progress.phase === 'SNAPSHOT' ? 'badge-blue' : (progress.phase === 'INCREMENTAL' ? 'badge-green' : '')">{{ phaseLabel(progress.phase) }}</span>
            <span v-if="progress.flinkState" class="muted">Flink: {{ progress.flinkState }}</span>
          </div>
        </div>
        <template v-if="progress.snapshotTotal">
          <div class="progress"><div class="progress-bar" :style="{ width: Math.min(100, progress.snapshotPercent || 0) + '%' }"></div></div>
          <div class="muted">全量 {{ fmtNum(progress.snapshotRecords) }} / {{ fmtNum(progress.snapshotTotal) }}（{{ (progress.snapshotPercent || 0).toFixed(1) }}%）</div>
        </template>
        <div class="grid grid-3" style="margin-top: 12px">
          <div>
            <div class="stat-label">增量记录（+ / ~ / -）</div>
            <div class="mono">+{{ fmtNum(progress.insertRecords) }} / ~{{ fmtNum(progress.updateRecords) }} / -{{ fmtNum(progress.deleteRecords) }}</div>
          </div>
          <div>
            <div class="stat-label">增量延迟</div>
            <div class="mono">{{ progress.lagMs != null ? fmtNum(progress.lagMs) + ' ms' : '-' }}</div>
          </div>
          <div>
            <div class="stat-label">快照已读</div>
            <div class="mono">{{ fmtNum(progress.snapshotRecords) }}</div>
          </div>
        </div>
        <div v-if="progress.message" class="hint" style="margin-top: 8px">{{ progress.message }}</div>
      </div>

      <div v-if="!isMysqlTarget && appendStatus?.status" class="card">
        <div class="card-head">
          <div class="section-title" style="margin: 0">追加表</div>
          <div class="toolbar">
            <span class="badge" :class="appendStatus.status === 'SUCCEEDED' ? 'badge-green' : (appendStatus.status === 'FAILED' ? 'badge-red' : 'badge-blue')">{{ appendStatus.status }}</span>
            <span v-if="appendStatus.tempTaskId" class="muted">临时任务 #{{ appendStatus.tempTaskId }}</span>
          </div>
        </div>
        <div class="muted">{{ appendStatus.message || '-' }}</div>
      </div>

      <div class="card">
        <div class="tabs">
          <button class="tab" :class="{ active: tab === 'overview' }" @click="setTab('overview')">概览</button>
          <button class="tab" :class="{ active: tab === 'yaml' }" @click="setTab('yaml')">作业配置</button>
          <button class="tab" :class="{ active: tab === 'runs' }" @click="setTab('runs')">运行记录</button>
          <button class="tab" :class="{ active: tab === 'ddl' }" @click="setTab('ddl')">DDL 事件</button>
        </div>

        <div v-if="tab === 'overview'">
          <div class="grid grid-2">
            <div>
              <div class="section-title">任务配置</div>
              <table>
                <tbody>
                  <tr><td class="muted">源</td><td>{{ task.sourceName }}</td></tr>
                  <tr><td class="muted">目标</td><td>{{ task.targetName }}</td></tr>
                  <tr><td class="muted">DDL 行为</td><td><span class="mono">{{ task.schemaChangeBehavior }}</span><div class="hint">{{ ddlHint(task.schemaChangeBehavior) }}</div></td></tr>
                  <tr><td class="muted">自动建表 / 加列 / 减列</td><td>{{ task.autoCreateTable ? '是' : '否' }} / {{ task.autoAddColumn ? '是' : '否' }} / {{ task.autoDropColumn ? '是' : '否' }}</td></tr>
                  <tr><td class="muted">重建目标表</td><td>{{ task.rebuildTargetTable ? '是（启动时删除后重建）' : '否' }}</td></tr>
                  <tr><td class="muted">自动改类型 / 改列名</td><td>{{ task.autoAlterColumnType ? '是' : '否' }} / {{ task.autoRenameColumn ? '是' : '否' }}</td></tr>
                  <tr><td class="muted">允许删表</td><td>{{ task.allowDropTable ? '是' : '否' }}</td></tr>
                  <tr><td class="muted">新表自动同步</td><td>{{ task.autoNewTables ? `是 · ${task.newTableTargetDatabase || '-'} · ${task.newTablePrefix || ''}[表名]${task.newTableSuffix || ''}` : '否' }}</td></tr>
                  <tr><td class="muted">Flink Job</td><td class="mono">{{ task.flinkJobId || '-' }}</td></tr>
                  <tr><td class="muted">开始 / 停止</td><td class="muted">{{ fmtTime(task.startedAt) }} / {{ fmtTime(task.stoppedAt) }}</td></tr>
                </tbody>
              </table>
            </div>
            <div>
              <div class="section-title">表映射</div>
              <div class="table-wrap" style="max-height: 420px; overflow-y: auto">
                <table>
                  <thead><tr><th>源</th><th>目标</th><th>过滤</th></tr></thead>
                  <tbody>
                    <tr v-for="m in task.tableMappings" :key="m.id">
                      <td class="mono">{{ m.sourceDatabase }}.{{ m.sourceTable }}</td>
                      <td class="mono">{{ m.targetDatabase }}.{{ m.targetTable }}</td>
                      <td class="mono muted">{{ m.filterSkipped ? '已跳过（无字段）' : (m.filterCondition || '-') }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
          </div>
          <div v-if="task.lastError" class="section">
            <div class="section-title" style="color: var(--red)">最近错误</div>
            <div class="code">{{ task.lastError }}</div>
          </div>
        </div>

        <div v-if="tab === 'yaml'">
          <div class="card-head">
            <span class="hint">这是将要提交给 Flink CDC 的 pipeline 配置。</span>
            <div class="toolbar">
              <button class="btn btn-sm" @click="loadYaml" :disabled="yamlLoading">{{ yamlLoading ? '生成中…' : '重新生成' }}</button>
              <button class="btn btn-sm" @click="copyYaml" :disabled="!yaml">复制</button>
            </div>
          </div>
          <div v-if="yamlLoading" class="empty"><div class="spinner" style="margin: 0 auto"></div></div>
          <pre v-else class="code">{{ yaml || '暂无配置' }}</pre>
        </div>

        <div v-if="tab === 'runs'">
          <div v-if="!runs.length" class="empty">还没有运行记录</div>
          <div v-else class="table-wrap">
            <table>
              <thead><tr><th>#</th><th>状态</th><th>Job</th><th>开始</th><th>结束</th><th>信息</th></tr></thead>
              <tbody>
                <tr v-for="run in runs" :key="run.id">
                  <td class="mono">{{ run.id }}</td>
                  <td><span class="badge" :class="runTone(run.status)">{{ statusLabel(run.status) }}</span></td>
                  <td class="mono">{{ run.flinkJobId || '-' }}</td>
                  <td class="muted">{{ fmtTime(run.startedAt) }}</td>
                  <td class="muted">{{ fmtTime(run.stoppedAt) }}</td>
                  <td class="muted">{{ run.message || '-' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div v-if="tab === 'ddl'">
          <div v-if="!ddl.length" class="empty">还没有 DDL 事件</div>
          <div v-else class="table-wrap">
            <table>
              <thead><tr><th>时间</th><th>表</th><th>类型</th><th>状态</th><th>SQL</th></tr></thead>
              <tbody>
                <tr v-for="event in ddl" :key="event.id">
                  <td class="muted">{{ fmtTime(event.createdAt) }}</td>
                  <td class="mono">{{ event.sourceTable }}</td>
                  <td>{{ event.eventType }}</td>
                  <td><span class="badge">{{ event.status }}</span></td>
                  <td class="mono">{{ event.ddlSql }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </template>

    <div v-if="appendOpen" class="modal-mask" @click.self="appendOpen = false">
      <div class="modal">
        <div class="modal-head">
          <h3>追加表</h3>
          <button class="btn btn-sm btn-ghost" @click="appendOpen = false">关闭</button>
        </div>
        <div class="field">
          <label>目标库</label>
          <input v-model="appendTargetDb" class="input mono" placeholder="YSFT" />
        </div>
        <div class="field">
          <label>新表（每行：源表,业务主键）</label>
          <textarea v-model="appendText" class="input mono" rows="8" placeholder="dbo.t1,uGUID&#10;dbo.t2,uGUID"></textarea>
          <div class="hint">无主键表必须填 uGUID 或 id；同一批只能用一种业务主键。</div>
        </div>
        <div class="hint">
          只有「运行中 + 已进入增量 + 已有完成 checkpoint」的原任务才能追加；全量阶段或已停止的任务请先完成全量。
          流程：暂停原任务 → 临时任务 snapshot 全量新表 → 停止临时任务 → 原任务从最近 checkpoint 位点继续。
          原任务勾选「重建目标表」时不允许追加。
        </div>
        <div class="modal-foot">
          <button class="btn" @click="appendOpen = false">取消</button>
          <button class="btn btn-primary" @click="submitAppend">开始追加</button>
        </div>
      </div>
    </div>
  </div>
</template>
