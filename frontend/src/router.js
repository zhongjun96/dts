import { createRouter, createWebHistory } from 'vue-router'
import Dashboard from './views/Dashboard.vue'
import DataSources from './views/DataSources.vue'
import Tasks from './views/Tasks.vue'
import TaskDetail from './views/TaskDetail.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/dashboard' },
    { path: '/dashboard', component: Dashboard, meta: { title: '总览' } },
    { path: '/datasources', component: DataSources, meta: { title: '数据源' } },
    { path: '/tasks', component: Tasks, meta: { title: '同步任务' } },
    { path: '/tasks/:id', component: TaskDetail, meta: { title: '任务详情' } },
  ],
})

router.afterEach((to) => {
  document.title = `${to.meta.title || 'DTS'} · Yisen DTS`
})

export default router
