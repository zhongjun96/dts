<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { api } from '../api'
import { notify, notifyError } from '../toast'
import { fmtTime } from '../format'

const loading = ref(true)
const rows = ref([])
const showModal = ref(false)
const editingId = ref(null)
const saving = ref(false)
const testing = ref(false)

const blankForm = () => ({
  name: '',
  type: 'MYSQL',
  host: '127.0.0.1',
  port: 3306,
  httpPort: null,
  databaseName: '',
  username: '',
  password: '',
  jdbcParams: '',
})
const form = reactive(blankForm())

const isOlap = computed(() => form.type === 'DORIS' || form.type === 'STARROCKS')

function typeLabel(type) {
  return { MYSQL: 'MySQL', SQLSERVER: 'SQL Server', DORIS: 'Doris', STARROCKS: 'StarRocks' }[type] || type
}
function typeTone(type) {
  return { MYSQL: 'badge-blue', SQLSERVER: 'badge-blue', DORIS: 'badge-amber', STARROCKS: 'badge-green' }[type] || ''
}

async function load() {
  loading.value = true
  try {
    rows.value = await api.datasources()
  } catch (e) {
    notifyError(e)
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, blankForm())
  showModal.value = true
}

function openEdit(row) {
  editingId.value = row.id
  Object.assign(form, {
    name: row.name,
    type: row.type,
    host: row.host,
    port: row.port,
    httpPort: row.httpPort,
    databaseName: row.databaseName || '',
    username: row.username || '',
    password: '',
    jdbcParams: row.jdbcParams || '',
  })
  showModal.value = true
}

function onTypeChange() {
  if (isOlap.value) {
    form.port = 9030
    form.httpPort = 8030
  } else if (form.type === 'SQLSERVER') {
    form.port = 1433
    form.httpPort = null
  } else {
    form.port = 3306
    form.httpPort = null
  }
}

function payload() {
  return {
    name: form.name,
    type: form.type,
    host: form.host,
    port: Number(form.port),
    httpPort: form.httpPort ? Number(form.httpPort) : null,
    databaseName: form.databaseName || null,
    username: form.username || null,
    password: form.password || null,
    jdbcParams: form.jdbcParams || null,
  }
}

async function save() {
  saving.value = true
  try {
    if (editingId.value) {
      await api.updateDatasource(editingId.value, payload())
      notify('数据源已更新', 'success')
    } else {
      await api.createDatasource(payload())
      notify('数据源已创建', 'success')
    }
    showModal.value = false
    await load()
  } catch (e) {
    notifyError(e)
  } finally {
    saving.value = false
  }
}

async function testForm() {
  testing.value = true
  try {
    await api.testDatasource(payload())
    notify('连接成功', 'success')
  } catch (e) {
    notifyError(e)
  } finally {
    testing.value = false
  }
}

async function testRow(row) {
  try {
    await api.testDatasourceById(row.id)
    notify(`${row.name} 连接成功`, 'success')
  } catch (e) {
    notifyError(e)
  }
}

async function remove(row) {
  if (!window.confirm(`确认删除数据源「${row.name}」？`)) return
  try {
    await api.deleteDatasource(row.id)
    notify('已删除', 'success')
    await load()
  } catch (e) {
    notifyError(e)
  }
}

/* metadata browser */
const browse = reactive({
  open: false,
  row: null,
  databases: [],
  database: '',
  tables: [],
  table: null,
  columns: [],
  loading: false,
})

async function openBrowse(row) {
  Object.assign(browse, {
    open: true,
    row,
    databases: [],
    database: '',
    tables: [],
    table: null,
    columns: [],
    loading: true,
  })
  try {
    browse.databases = await api.databases(row.id)
    if (browse.databases.length) {
      browse.database = row.databaseName && browse.databases.includes(row.databaseName)
        ? row.databaseName
        : browse.databases[0]
      await loadTables()
    }
  } catch (e) {
    notifyError(e)
  } finally {
    browse.loading = false
  }
}

async function loadTables() {
  if (!browse.database) return
  browse.loading = true
  browse.table = null
  browse.columns = []
  try {
    browse.tables = await api.tables(browse.row.id, browse.database)
  } catch (e) {
    notifyError(e)
  } finally {
    browse.loading = false
  }
}

async function loadColumns(table) {
  browse.table = table
  browse.loading = true
  try {
    browse.columns = await api.columns(browse.row.id, browse.database, table.name)
  } catch (e) {
    notifyError(e)
  } finally {
    browse.loading = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2>数据源</h2>
        <p>配置 MySQL 源端，以及 Doris / StarRocks 目标端。</p>
      </div>
      <button class="btn btn-primary" @click="openCreate">+ 新建数据源</button>
    </div>

    <div class="card">
      <div v-if="loading" class="empty"><div class="spinner" style="margin: 0 auto"></div></div>
      <div v-else-if="!rows.length" class="empty">
        <strong>还没有数据源</strong>
        先添加一个 MySQL 源端，再添加 Doris 或 StarRocks 目标端。
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>名称</th><th>类型</th><th>地址</th><th>库</th><th>账号</th><th>更新时间</th><th style="width: 230px">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="row.id">
              <td><strong>{{ row.name }}</strong><div class="muted mono">#{{ row.id }}</div></td>
              <td><span class="badge" :class="typeTone(row.type)">{{ typeLabel(row.type) }}</span></td>
              <td class="mono">{{ row.host }}:{{ row.port }}<span v-if="row.httpPort" class="muted"> / http {{ row.httpPort }}</span></td>
              <td>{{ row.databaseName || '-' }}</td>
              <td>{{ row.username || '-' }}</td>
              <td class="muted">{{ fmtTime(row.updatedAt) }}</td>
              <td>
                <div class="toolbar">
                  <button class="btn btn-sm" @click="testRow(row)">测试</button>
                  <button class="btn btn-sm" @click="openBrowse(row)">浏览</button>
                  <button class="btn btn-sm" @click="openEdit(row)">编辑</button>
                  <button class="btn btn-sm btn-danger" @click="remove(row)">删除</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div v-if="showModal" class="modal-mask" @click.self="showModal = false">
      <div class="modal">
        <div class="modal-head">
          <h3>{{ editingId ? '编辑数据源' : '新建数据源' }}</h3>
          <button class="btn btn-sm btn-ghost" @click="showModal = false">关闭</button>
        </div>

        <div class="grid grid-2">
          <div class="field">
            <label>名称</label>
            <input v-model="form.name" class="input" placeholder="例如：订单库 / Doris 数仓" />
          </div>
          <div class="field">
            <label>类型</label>
            <select v-model="form.type" class="select" @change="onTypeChange">
              <option value="MYSQL">MySQL（源 / 目标）</option>
              <option value="SQLSERVER">SQL Server（源）</option>
              <option value="DORIS">Apache Doris（目标）</option>
              <option value="STARROCKS">StarRocks（目标）</option>
            </select>
          </div>
          <div class="field">
            <label>主机</label>
            <input v-model="form.host" class="input" placeholder="127.0.0.1" />
          </div>
          <div class="field">
            <label>{{ isOlap ? 'MySQL 协议端口（FE）' : '端口' }}</label>
            <input v-model.number="form.port" class="input" type="number" />
          </div>
          <div v-if="isOlap" class="field">
            <label>FE HTTP 端口（Stream Load）</label>
            <input v-model.number="form.httpPort" class="input" type="number" placeholder="8030" />
          </div>
          <div class="field">
            <label>默认数据库（可空）</label>
            <input v-model="form.databaseName" class="input" placeholder="例如：demo" />
          </div>
          <div class="field">
            <label>用户名</label>
            <input v-model="form.username" class="input" placeholder="root" />
          </div>
          <div class="field">
            <label>密码</label>
            <input v-model="form.password" class="input" type="password" :placeholder="editingId ? '留空表示不修改' : '密码'" />
          </div>
        </div>

        <div class="field" style="margin-top: 12px">
          <label>JDBC 额外参数（可空）</label>
          <input v-model="form.jdbcParams" class="input mono" placeholder="例如：&useSSL=false&connectTimeout=5000" />
        </div>

        <div class="modal-foot">
          <button class="btn" @click="testForm" :disabled="testing">{{ testing ? '测试中…' : '测试连接' }}</button>
          <button class="btn btn-primary" @click="save" :disabled="saving">{{ saving ? '保存中…' : '保存' }}</button>
        </div>
      </div>
    </div>

    <template v-if="browse.open">
      <div class="drawer-mask" @click="browse.open = false"></div>
      <aside class="drawer">
        <div class="modal-head">
          <h3>{{ browse.row?.name }} · 元数据</h3>
          <button class="btn btn-sm btn-ghost" @click="browse.open = false">关闭</button>
        </div>

        <div class="field">
          <label>数据库</label>
          <select v-model="browse.database" class="select" @change="loadTables">
            <option v-for="db in browse.databases" :key="db" :value="db">{{ db }}</option>
          </select>
        </div>

        <div v-if="browse.loading" class="empty"><div class="spinner" style="margin: 0 auto"></div></div>

        <div v-else class="grid grid-2" style="margin-top: 14px; align-items: start">
          <div class="card" style="box-shadow: none">
            <div class="card-head"><h3>表</h3><span class="sub">{{ browse.tables.length }}</span></div>
            <div v-if="!browse.tables.length" class="empty">没有表</div>
            <div v-else class="table-wrap">
              <table>
                <tbody>
                  <tr v-for="t in browse.tables" :key="t.name" @click="loadColumns(t)" style="cursor: pointer">
                    <td>
                      <strong>{{ t.name }}</strong>
                      <div class="muted mono">{{ t.rows ?? '-' }} rows</div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>

          <div class="card" style="box-shadow: none">
            <div class="card-head"><h3>字段</h3><span class="sub">{{ browse.table?.name || '-' }}</span></div>
            <div v-if="!browse.columns.length" class="empty">选择左侧表查看字段</div>
            <div v-else class="table-wrap">
              <table>
                <thead><tr><th>字段</th><th>类型</th><th>PK</th></tr></thead>
                <tbody>
                  <tr v-for="c in browse.columns" :key="c.name">
                    <td class="mono">{{ c.name }}</td>
                    <td class="mono">{{ c.columnType || c.dataType }}</td>
                    <td><span v-if="c.primaryKey" class="badge badge-blue">PK</span></td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </div>
      </aside>
    </template>
  </div>
</template>
