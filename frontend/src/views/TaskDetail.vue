<script setup>
import { computed, onMounted, ref } from 'vue'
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

const id = computed(() => route.params.id)

async function load() {
  loading.value = true
  try {
    const [t, r, d] = await Promise.all([api.task(id.value), api.taskRuns(id.value), api.taskDdl(id.value)])
    task.value = t
    runs.value = r
    ddl.value = d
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
  try {
    task.value = await api.startTask(id.value)
    notify('任务已启动', 'success')
    await load()
  } catch (e) {
    notifyError(e)
    await load()
  }
}

async function stop() {
  try {
    task.value = await api.stopTask(id.value)
    notify('任务已停止', 'success')
    await load()
  } catch (e) {
    notifyError(e)
  }
}

async function copyYaml() {
  try {
    await navigator.clipboard.writeText(yaml.value)
    notify('YAML 已复制', 'success')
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

onMounted(load)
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

      <div class="card">
        <div class="tabs">
          <button class="tab" :class="{ active: tab === 'overview' }" @click="setTab('overview')">概览</button>
          <button class="tab" :class="{ active: tab === 'yaml' }" @click="setTab('yaml')">Pipeline YAML</button>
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
              <div class="table-wrap">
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
          <pre v-else class="code">{{ yaml || '暂无 YAML' }}</pre>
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
  </div>
</template>
