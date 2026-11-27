<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import ToastHost from './components/ToastHost.vue'

const route = useRoute()
const title = computed(() => route.meta.title || 'Yisen DTS')
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand">
        <div class="brand-mark">DTS</div>
        <div>
          <div class="brand-name">Yisen DTS</div>
          <div class="brand-sub">Data Transmission Service</div>
        </div>
      </div>

      <nav class="nav">
        <RouterLink to="/dashboard" class="nav-item">
          <span class="nav-icon">◫</span> 总览
        </RouterLink>
        <RouterLink to="/datasources" class="nav-item">
          <span class="nav-icon">◈</span> 数据源
        </RouterLink>
        <RouterLink to="/tasks" class="nav-item">
          <span class="nav-icon">⇄</span> 同步任务
        </RouterLink>
      </nav>

      <div class="sidebar-foot">
        <div class="env-dot"></div>
        <div>
          <div class="foot-title">单机模式</div>
          <div class="foot-sub">Flink CDC · MySQL → Doris / StarRocks</div>
        </div>
      </div>
    </aside>

    <main class="main">
      <header class="topbar">
        <div>
          <div class="eyebrow">YISEN · DATA PLATFORM</div>
          <h1>{{ title }}</h1>
        </div>
        <div class="topbar-right">
          <span class="pill">v0.1.0</span>
        </div>
      </header>

      <section class="content">
        <RouterView />
      </section>
    </main>

    <ToastHost />
  </div>
</template>
