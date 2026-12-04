<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../api'
import { notify, notifyError } from '../toast'
import { fmtTime, statusLabel, statusTone } from '../format'

const router = useRouter()
const loading = ref(true)
const tasks = ref([])
const datasources = ref([])
const showModal = ref(false)
const editingId = ref(null)
const saving = ref(false)

const blankMapping = () => ({
  sourceDatabase: '',
  sourceTable: '',
  targetDatabase: '',
  targetTable: '',
  filterCondition: '',
  keyColumns: '',
  enabled: true,
})

const blankForm = () => ({
  name: '',
  sourceId: null,
  targetId: null,
  startupMode: 'INITIAL',
  binlogFile: '',
  binlogPos: null,
  gtidSet: '',
  startTimestampMs: null,
  parallelism: 4,
  checkpointIntervalMs: 5000,
  schemaChangeBehavior: 'TRY_EVOLVE',
  autoCreateTable: true,
  autoAddColumn: true,
  autoDropColumn: true,
  autoAlterColumnType: true,
  autoRenameColumn: true,
  allowDropTable: false,
  autoNewTables: false,
  newTableTargetDatabase: '',
  newTablePrefix: '',
  newTableSuffix: '',
  tableMappings: [blankMapping()],
})
const form = reactive(blankForm())

const mysqlSources = computed(() => datasources.value.filter((d) => d.type === 'MYSQL' || d.type === 'SQLSERVER'))
const targets = computed(() => datasources.value.filter((d) => d.type === 'DORIS' || d.type === 'STARROCKS'))
const source = computed(() => datasources.value.find((d) => d.id === form.sourceId))
const isSqlServerSource = computed(() => source.value?.type === 'SQLSERVER')
const target = computed(() => datasources.value.find((d) => d.id === form.targetId))
const ddlBehaviorHint = computed(() => ({
  TRY_EVOLVE: '推荐：尽量执行 DDL；目标端不支持时容忍并继续，可能出现少量结构差异。',
  EVOLVE: '严格：所有 DDL 必须执行成功，目标端不支持时任务直接失败。',
  LENIENT: '尽量兼容：把不支持的 DDL 转成兼容操作，尽量不丢数据；默认忽略 truncate/drop table。',
  IGNORE: '忽略所有 DDL，只同步数据；表结构需要人工维护。',
}[form.schemaChangeBehavior] || ''))

function typeLabel(type) {
  return { MYSQL: 'MySQL', SQLSERVER: 'SQL Server', DORIS: 'Doris', STARROCKS: 'StarRocks' }[type] || type
}
function typeTone(type) {
  return { MYSQL: 'badge-blue', DORIS: 'badge-amber', STARROCKS: 'badge-green' }[type] || ''
}

async function load() {
  loading.value = true
  try {
    const [taskList, dsList] = await Promise.all([api.tasks(), api.datasources()])
    tasks.value = taskList
    datasources.value = dsList
  } catch (e) {
    notifyError(e)
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, blankForm())
  form.sourceId = mysqlSources.value[0]?.id ?? null
  form.targetId = targets.value[0]?.id ?? null
  if (source.value?.databaseName) {
    form.tableMappings[0].sourceDatabase = source.value.databaseName
  }
  if (target.value?.databaseName) {
    form.tableMappings[0].targetDatabase = target.value.databaseName
  }
  showModal.value = true
}

function openEdit(task) {
  editingId.value = task.id
  Object.assign(form, {
    name: task.name,
    sourceId: task.sourceId,
    targetId: task.targetId,
    startupMode: task.startupMode,
    binlogFile: task.binlogFile || '',
    binlogPos: task.binlogPos,
    gtidSet: task.gtidSet || '',
    startTimestampMs: task.startTimestampMs,
    parallelism: task.parallelism,
    checkpointIntervalMs: task.checkpointIntervalMs,
    schemaChangeBehavior: task.schemaChangeBehavior,
    autoCreateTable: task.autoCreateTable,
    autoAddColumn: task.autoAddColumn,
    autoDropColumn: task.autoDropColumn,
    autoAlterColumnType: task.autoAlterColumnType,
    autoRenameColumn: task.autoRenameColumn,
    allowDropTable: task.allowDropTable,
    autoNewTables: task.autoNewTables || false,
    newTableTargetDatabase: task.newTableTargetDatabase || '',
    newTablePrefix: task.newTablePrefix || '',
    newTableSuffix: task.newTableSuffix || '',
    tableMappings: task.tableMappings.map((m) => ({
      sourceDatabase: m.sourceDatabase,
      sourceTable: m.sourceTable,
      targetDatabase: m.targetDatabase,
      targetTable: m.targetTable,
      filterCondition: m.filterCondition || '',
      keyColumns: m.keyColumns || '',
      enabled: m.enabled,
    })),
  })
  if (!form.tableMappings.length) form.tableMappings = [blankMapping()]
  showModal.value = true
}

function addMapping() {
  form.tableMappings.push({
    ...blankMapping(),
    sourceDatabase: source.value?.databaseName || form.tableMappings[0]?.sourceDatabase || '',
    targetDatabase: target.value?.databaseName || form.tableMappings[0]?.targetDatabase || '',
  })
}

function removeMapping(index) {
  form.tableMappings.splice(index, 1)
}

function payload() {
  return {
    name: form.name,
    sourceId: form.sourceId,
    targetId: form.targetId,
    startupMode: form.startupMode,
    binlogFile: form.binlogFile || null,
    binlogPos: form.binlogPos ? Number(form.binlogPos) : null,
    gtidSet: form.gtidSet || null,
    startTimestampMs: form.startTimestampMs ? Number(form.startTimestampMs) : null,
    parallelism: Number(form.parallelism),
    checkpointIntervalMs: Number(form.checkpointIntervalMs),
    schemaChangeBehavior: form.schemaChangeBehavior,
    autoCreateTable: form.autoCreateTable,
    autoAddColumn: form.autoAddColumn,
    autoDropColumn: form.autoDropColumn,
    autoAlterColumnType: form.autoAlterColumnType,
    autoRenameColumn: form.autoRenameColumn,
    allowDropTable: form.allowDropTable,
    autoNewTables: form.autoNewTables,
    newTableTargetDatabase: form.newTableTargetDatabase || null,
    newTablePrefix: form.newTablePrefix || null,
    newTableSuffix: form.newTableSuffix || null,
    tableMappings: form.tableMappings.map((m) => ({
      sourceDatabase: m.sourceDatabase,
      sourceTable: m.sourceTable,
      targetDatabase: m.targetDatabase,
      targetTable: m.targetTable,
      filterCondition: m.filterCondition || null,
      keyColumns: m.keyColumns || null,
      enabled: !!m.enabled,
    })),
  }
}

async function save() {
  saving.value = true
  try {
    if (editingId.value) {
      await api.updateTask(editingId.value, payload())
      notify('任务已更新', 'success')
    } else {
      await api.createTask(payload())
      notify('任务已创建', 'success')
    }
    showModal.value = false
    await load()
  } catch (e) {
    notifyError(e)
  } finally {
    saving.value = false
  }
}

async function start(task) {
  try {
    await api.startTask(task.id)
    notify('任务已启动', 'success')
    await load()
  } catch (e) {
    notifyError(e)
    await load()
  }
}

async function stop(task) {
  try {
    await api.stopTask(task.id)
    notify('任务已停止', 'success')
    await load()
  } catch (e) {
    notifyError(e)
  }
}

async function remove(task) {
  if (!window.confirm(`确认删除任务「${task.name}」？`)) return
  try {
    await api.deleteTask(task.id)
    notify('已删除', 'success')
    await load()
  } catch (e) {
    notifyError(e)
  }
}

/* batch mapping */
const batch = reactive({
  open: false,
  sourceDb: '',
  targetDb: '',
  prefix: '',
  suffix: '',
  filter: '',
  databases: [],
  targetDatabases: [],
  targets: {},
  tables: [],
  selected: [],
  loading: false,
})

async function openBatch() {
  if (!form.sourceId) {
    notify('先选择源数据源', 'error')
    return
  }
  if (!form.targetId) {
    notify('先选择目标数据源', 'error')
    return
  }
  Object.assign(batch, {
    open: true,
    sourceDb: form.tableMappings[0]?.sourceDatabase || source.value?.databaseName || '',
    targetDb: form.tableMappings[0]?.targetDatabase || target.value?.databaseName || '',
    prefix: '',
    suffix: '',
    filter: form.tableMappings[0]?.filterCondition || '',
    databases: [],
    targetDatabases: [],
    targets: {},
    tables: [],
    selected: [],
    loading: true,
  })
  try {
    const [sourceDbs, targetDbs] = await Promise.all([
      api.databases(form.sourceId),
      api.databases(form.targetId).catch(() => []),
    ])
    batch.databases = sourceDbs
    batch.targetDatabases = targetDbs
    if (!batch.sourceDb && batch.databases.length) batch.sourceDb = batch.databases[0]
    if (!batch.targetDb && batch.targetDatabases.length) batch.targetDb = batch.targetDatabases[0]
    await loadBatchTables()
  } catch (e) {
    notifyError(e)
  } finally {
    batch.loading = false
  }
}

async function loadBatchTables() {
  if (!batch.sourceDb) return
  batch.loading = true
  batch.selected = []
  batch.targets = {}
  try {
    batch.tables = await api.tables(form.sourceId, batch.sourceDb)
    for (const table of batch.tables) {
      batch.targets[table.name] = batch.targetDb || batch.sourceDb
    }
  } catch (e) {
    notifyError(e)
  } finally {
    batch.loading = false
  }
}

function applyTargetDbToAll() {
  for (const table of batch.tables) {
    batch.targets[table.name] = batch.targetDb || batch.sourceDb
  }
}

function targetDbFor(tableName) {
  return batch.targets[tableName] || batch.targetDb || batch.sourceDb
}

function tableBaseName(name) {
  const index = name.indexOf('.')
  return index >= 0 ? name.substring(index + 1) : name
}

function applyBatch() {
  const existing = new Set(form.tableMappings.map((m) => `${m.sourceDatabase}.${m.sourceTable}`))
  for (const table of batch.tables) {
    if (!batch.selected.includes(table.name)) continue
    const key = `${batch.sourceDb}.${table.name}`
    if (existing.has(key)) continue
    form.tableMappings.push({
      sourceDatabase: batch.sourceDb,
      sourceTable: table.name,
      targetDatabase: targetDbFor(table.name),
      targetTable: `${batch.prefix}${tableBaseName(table.name)}${batch.suffix}`,
      filterCondition: batch.filter,
      keyColumns: '',
      enabled: true,
    })
    existing.add(key)
  }
  if (form.tableMappings.length && form.tableMappings[0].sourceTable === '') {
    form.tableMappings.shift()
  }
  batch.open = false
  notify(`已添加 ${batch.selected.length} 张表`, 'success')
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2>同步任务</h2>
        <p>配置源表、目标表、过滤条件和 DDL 策略。</p>
      </div>
      <button class="btn btn-primary" @click="openCreate">+ 新建任务</button>
    </div>

    <div class="card">
      <div v-if="loading" class="empty"><div class="spinner" style="margin: 0 auto"></div></div>
      <div v-else-if="!tasks.length" class="empty">
        <strong>还没有同步任务</strong>
        新建任务，选择 MySQL 源端和 Doris/StarRocks 目标端。
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>任务</th><th>链路</th><th>表数</th><th>启动方式</th><th>状态</th><th>更新时间</th><th style="width: 300px">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="task in tasks" :key="task.id">
              <td>
                <RouterLink :to="`/tasks/${task.id}`"><strong>{{ task.name }}</strong></RouterLink>
                <div class="muted mono">#{{ task.id }}</div>
              </td>
              <td>
                <span class="badge badge-blue">{{ task.sourceName }}</span>
                <span class="muted"> → </span>
                <span class="badge badge-green">{{ task.targetName }}</span>
              </td>
              <td class="mono">{{ task.tableMappings.length }}</td>
              <td>{{ task.startupMode }}</td>
              <td><span class="badge" :class="statusTone(task.status)">{{ statusLabel(task.status) }}</span></td>
              <td class="muted">{{ fmtTime(task.updatedAt) }}</td>
              <td>
                <div class="toolbar">
                  <button v-if="task.status !== 'RUNNING'" class="btn btn-sm btn-primary" @click="start(task)">启动</button>
                  <button v-else class="btn btn-sm" @click="stop(task)">停止</button>
                  <button class="btn btn-sm" @click="openEdit(task)">编辑</button>
                  <button class="btn btn-sm" @click="router.push(`/tasks/${task.id}`)">详情</button>
                  <button class="btn btn-sm btn-danger" @click="remove(task)">删除</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div v-if="showModal" class="modal-mask" @click.self="showModal = false">
      <div class="modal modal-lg">
        <div class="modal-head">
          <h3>{{ editingId ? '编辑任务' : '新建任务' }}</h3>
          <button class="btn btn-sm btn-ghost" @click="showModal = false">关闭</button>
        </div>

        <div class="grid grid-2">
          <div class="field">
            <label>任务名称</label>
            <input v-model="form.name" class="input" placeholder="例如：订单库 → Doris 租户 1001" />
          </div>
          <div class="field">
            <label>启动方式</label>
            <select v-model="form.startupMode" class="select">
              <option value="INITIAL">全量 + 增量（自动切换）</option>
              <option value="LATEST_OFFSET">仅从最新位点增量</option>
              <option value="SPECIFIC_OFFSET" :disabled="isSqlServerSource">从指定 binlog 位点增量</option>
              <option value="TIMESTAMP">从指定时间戳增量</option>
            </select>
          </div>
          <div class="field">
            <label>源数据源（MySQL / SQL Server）</label>
            <select v-model="form.sourceId" class="select">
              <option :value="null" disabled>请选择</option>
              <option v-for="ds in mysqlSources" :key="ds.id" :value="ds.id">{{ ds.name }} · {{ ds.host }}:{{ ds.port }}</option>
            </select>
          </div>
          <div class="field">
            <label>目标数据源</label>
            <select v-model="form.targetId" class="select">
              <option :value="null" disabled>请选择</option>
              <option v-for="ds in targets" :key="ds.id" :value="ds.id">{{ ds.name }} · {{ typeLabel(ds.type) }}</option>
            </select>
          </div>
        </div>

        <div v-if="form.startupMode === 'SPECIFIC_OFFSET'" class="grid grid-2" style="margin-top: 12px">
          <div class="field">
            <label>binlog file</label>
            <input v-model="form.binlogFile" class="input mono" placeholder="mysql-bin.000123" />
          </div>
          <div class="field">
            <label>binlog pos</label>
            <input v-model.number="form.binlogPos" class="input mono" type="number" placeholder="456789" />
          </div>
          <div class="field" style="grid-column: span 2">
            <label>或 GTID set（优先于 file/pos）</label>
            <input v-model="form.gtidSet" class="input mono" placeholder="3e11fa47-71ca-11e1-9e33-c80aa9429562:1-5" />
          </div>
        </div>

        <div v-if="form.startupMode === 'TIMESTAMP'" class="field" style="margin-top: 12px">
          <label>起始时间戳（毫秒）</label>
          <input v-model.number="form.startTimestampMs" class="input mono" type="number" placeholder="1735689600000" />
        </div>

        <div class="grid grid-4" style="margin-top: 12px">
          <div class="field">
            <label>并行度</label>
            <input v-model.number="form.parallelism" class="input" type="number" min="1" max="64" />
          </div>
          <div class="field">
            <label>Checkpoint（毫秒）</label>
            <input v-model.number="form.checkpointIntervalMs" class="input" type="number" min="1000" step="1000" />
          </div>
          <div class="field">
            <label>DDL 行为</label>
            <select v-model="form.schemaChangeBehavior" class="select" :title="ddlBehaviorHint">
              <option value="TRY_EVOLVE">try_evolve（推荐）</option>
              <option value="EVOLVE">evolve（严格）</option>
              <option value="LENIENT">lenient（尽量兼容）</option>
              <option value="IGNORE">ignore（忽略 DDL）</option>
            </select>
            <div class="hint">{{ ddlBehaviorHint }}</div>
          </div>
          <div class="field">
            <label>目标端</label>
            <div class="muted" style="padding-top: 9px">{{ target ? `${typeLabel(target.type)} · ${target.host}` : '未选择' }}</div>
          </div>
        </div>

        <div class="section">
          <div class="section-title">DDL 自动策略</div>
          <div class="grid grid-4">
            <label class="checkbox"><input type="checkbox" v-model="form.autoCreateTable" /> 自动建表</label>
            <label class="checkbox"><input type="checkbox" v-model="form.autoAddColumn" /> 自动加字段</label>
            <label class="checkbox"><input type="checkbox" v-model="form.autoDropColumn" /> 自动减字段</label>
            <label class="checkbox"><input type="checkbox" v-model="form.autoAlterColumnType" /> 自动改类型</label>
            <label class="checkbox"><input type="checkbox" v-model="form.autoRenameColumn" /> 自动改列名</label>
            <label class="checkbox"><input type="checkbox" v-model="form.allowDropTable" /> 允许删表（默认关闭）</label>
          </div>
        </div>

        <div class="section">
          <div class="section-title">新表自动同步</div>
          <label class="checkbox"><input type="checkbox" v-model="form.autoNewTables" :disabled="isSqlServerSource" /> 运行中新建的表自动纳入同步（按下面的目标库和前后缀自动映射）</label>
          <div v-if="isSqlServerSource" class="hint">SQL Server 首版暂不支持运行中新表自动发现；已有表可以正常同步。</div>
          <div v-if="form.autoNewTables" class="grid grid-4" style="margin-top: 10px">
            <div class="field">
              <label>新表目标库</label>
              <input v-model="form.newTableTargetDatabase" class="input mono" placeholder="例如 ods" />
            </div>
            <div class="field">
              <label>新表前缀</label>
              <input v-model="form.newTablePrefix" class="input mono" placeholder="例如 ods_" />
            </div>
            <div class="field">
              <label>新表后缀</label>
              <input v-model="form.newTableSuffix" class="input mono" placeholder="例如 _snapshot" />
            </div>
            <div class="field">
              <label>说明</label>
              <div class="hint" style="padding-top: 9px">新表按「前缀 + 源表名 + 后缀」映射；只同步表结构和 binlog 变更。</div>
            </div>
          </div>
        </div>

        <div class="section">
          <div class="card-head">
            <div>
              <div class="section-title" style="margin: 0">表映射</div>
              <div class="hint">支持库表重命名；过滤条件例如 tenant_id = 1001。</div>
            </div>
            <div class="toolbar">
              <button class="btn btn-sm" @click="openBatch">批量映射</button>
              <button class="btn btn-sm" @click="addMapping">+ 单表</button>
            </div>
          </div>

          <div class="mapping-row mapping-head">
            <div>源库</div><div>源表</div><div>目标库</div><div>目标表</div><div>过滤条件</div><div></div>
          </div>
          <div v-for="(m, index) in form.tableMappings" :key="index" class="mapping-row" style="margin-top: 8px">
            <input v-model="m.sourceDatabase" class="input mono" placeholder="demo" />
            <input v-model="m.sourceTable" class="input mono" placeholder="orders" />
            <input v-model="m.targetDatabase" class="input mono" placeholder="ods" />
            <input v-model="m.targetTable" class="input mono" placeholder="ods_orders" />
            <input v-model="m.filterCondition" class="input mono" placeholder="tenant_id = 1001" />
            <button class="btn btn-sm btn-danger" @click="removeMapping(index)">×</button>
          </div>
        </div>

        <div class="modal-foot">
          <button class="btn" @click="showModal = false">取消</button>
          <button class="btn btn-primary" @click="save" :disabled="saving">{{ saving ? '保存中…' : '保存任务' }}</button>
        </div>
      </div>
    </div>

    <div v-if="batch.open" class="modal-mask" @click.self="batch.open = false">
      <div class="modal">
        <div class="modal-head">
          <h3>批量映射</h3>
          <button class="btn btn-sm btn-ghost" @click="batch.open = false">关闭</button>
        </div>

        <div class="grid grid-2">
          <div class="field">
            <label>源数据库</label>
            <select v-model="batch.sourceDb" class="select" @change="loadBatchTables">
              <option v-for="db in batch.databases" :key="db" :value="db">{{ db }}</option>
            </select>
          </div>
          <div class="field">
            <label>目标数据库（默认）</label>
            <div class="toolbar">
              <input v-model="batch.targetDb" class="input mono" list="batch-target-dbs" placeholder="ods" style="flex: 1" />
              <button class="btn btn-sm" @click="applyTargetDbToAll">应用到全部</button>
            </div>
            <datalist id="batch-target-dbs">
              <option v-for="db in batch.targetDatabases" :key="db" :value="db" />
            </datalist>
            <div class="hint">可以给每张表单独改目标库；前缀/后缀只改表名。</div>
          </div>
          <div class="field">
            <label>表名前缀</label>
            <input v-model="batch.prefix" class="input mono" placeholder="ods_" />
          </div>
          <div class="field">
            <label>表名后缀</label>
            <input v-model="batch.suffix" class="input mono" placeholder="_snapshot" />
          </div>
        </div>

        <div class="field" style="margin-top: 12px">
          <label>统一过滤条件（可空）</label>
          <input v-model="batch.filter" class="input mono" placeholder="tenant_id = 1001" />
          <div class="hint">没有该字段的表会自动跳过过滤，不会让任务报错。</div>
        </div>

        <div class="section">
          <div class="card-head">
            <div class="section-title" style="margin: 0">选择表</div>
            <div class="toolbar">
              <span class="muted">已选 {{ batch.selected.length }} 张</span>
              <button class="btn btn-sm" @click="batch.selected = batch.tables.map((t) => t.name)">全选</button>
              <button class="btn btn-sm" @click="batch.selected = []">清空</button>
            </div>
          </div>
          <div v-if="batch.loading" class="empty"><div class="spinner" style="margin: 0 auto"></div></div>
          <div v-else-if="!batch.tables.length" class="empty">这个库没有表</div>
          <div v-else style="max-height: 340px; overflow: auto; border: 1px solid var(--line); border-radius: 10px; padding: 8px">
            <div class="batch-row batch-row-head">
              <span>源表</span><span>行数</span><span>目标库</span>
            </div>
            <div v-for="t in batch.tables" :key="t.name" class="batch-row">
              <label class="checkbox">
                <input type="checkbox" :value="t.name" v-model="batch.selected" />
                <span class="mono">{{ t.name }}</span>
              </label>
              <span class="muted mono">{{ t.rows ?? '-' }}</span>
              <input v-model="batch.targets[t.name]" class="input mono" placeholder="目标库" />
            </div>
          </div>
        </div>

        <div class="modal-foot">
          <button class="btn" @click="batch.open = false">取消</button>
          <button class="btn btn-primary" @click="applyBatch" :disabled="!batch.selected.length">添加 {{ batch.selected.length }} 张表</button>
        </div>
      </div>
    </div>
  </div>
</template>
