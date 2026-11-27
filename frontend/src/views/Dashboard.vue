<script setup>
import { onMounted, ref } from 'vue'
import { api } from '../api'
import { notifyError } from '../toast'
import { fmtTime, runTone, statusLabel, statusTone } from '../format'

const loading = ref(true)
const summary = ref(null)

async function load() {
  loading.value = true
  try {
    summary.value = await api.summary()
  } catch (e) {
    notifyError(e)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2>运行总览</h2>
        <p>数据源、同步任务和最近运行状态。</p>
      </div>
      <button class="btn" @click="load" :disabled="loading">刷新</button>
    </div>

    <div v-if="loading" class="card empty"><div class="spinner" style="margin: 0 auto"></div></div>

    <template v-else-if="summary">
      <div class="grid grid-4">
        <div class="card">
          <div class="stat-label">数据源</div>
          <div class="stat-value">{{ summary.datasourceCount }}</div>
          <div class="stat-hint">MySQL / Doris / StarRocks</div>
        </div>
        <div class="card">
          <div class="stat-label">同步任务</div>
          <div class="stat-value">{{ summary.taskCount }}</div>
          <div class="stat-hint">已配置的 pipeline</div>
        </div>
        <div class="card">
          <div class="stat-label">运行中</div>
          <div class="stat-value" style="color: var(--green)">{{ summary.status.RUNNING || 0 }}</div>
          <div class="stat-hint">实时增量任务</div>
        </div>
        <div class="card">
          <div class="stat-label">失败</div>
          <div class="stat-value" style="color: var(--red)">{{ summary.status.FAILED || 0 }}</div>
          <div class="stat-hint">需要处理</div>
        </div>
      </div>

      <div class="grid grid-2">
        <div class="card">
          <div class="card-head">
            <h3>任务状态</h3>
            <RouterLink to="/tasks" class="muted">查看全部 →</RouterLink>
          </div>
          <div class="table-wrap">
            <table>
              <thead><tr><th>状态</th><th>数量</th></tr></thead>
              <tbody>
                <tr v-for="(count, key) in summary.status" :key="key">
                  <td><span class="badge" :class="statusTone(key)">{{ statusLabel(key) }}</span></td>
                  <td class="mono">{{ count }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="card">
          <div class="card-head">
            <h3>最近运行</h3>
            <span class="sub">最近 10 条</span>
          </div>
          <div v-if="!summary.recentRuns?.length" class="empty">
            <strong>还没有运行记录</strong>
            创建任务后点击「启动」。
          </div>
          <div v-else class="table-wrap">
            <table>
              <thead><tr><th>任务</th><th>状态</th><th>开始时间</th></tr></thead>
              <tbody>
                <tr v-for="run in summary.recentRuns" :key="run.id">
                  <td><RouterLink :to="`/tasks/${run.taskId}`">#{{ run.taskId }}</RouterLink></td>
                  <td><span class="badge" :class="runTone(run.status)">{{ statusLabel(run.status) }}</span></td>
                  <td class="muted">{{ fmtTime(run.startedAt) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>
