import axios from 'axios'

const http = axios.create({ baseURL: '/api', timeout: 30000 })

http.interceptors.response.use(
  (res) => res,
  (err) => {
    const message = err.response?.data?.error || err.message || '请求失败'
    return Promise.reject(new Error(message))
  },
)

export const api = {
  summary: () => http.get('/dashboard/summary').then((r) => r.data),

  datasources: () => http.get('/datasources').then((r) => r.data),
  datasource: (id) => http.get(`/datasources/${id}`).then((r) => r.data),
  createDatasource: (body) => http.post('/datasources', body).then((r) => r.data),
  updateDatasource: (id, body) => http.put(`/datasources/${id}`, body).then((r) => r.data),
  deleteDatasource: (id) => http.delete(`/datasources/${id}`).then((r) => r.data),
  testDatasource: (body) => http.post('/datasources/test', body).then((r) => r.data),
  testDatasourceById: (id) => http.post(`/datasources/${id}/test`).then((r) => r.data),
  databases: (id) => http.get(`/datasources/${id}/databases`).then((r) => r.data),
  tables: (id, database) => http.get(`/datasources/${id}/tables`, { params: { database } }).then((r) => r.data),
  columns: (id, database, table) =>
    http.get(`/datasources/${id}/columns`, { params: { database, table } }).then((r) => r.data),

  tasks: () => http.get('/tasks').then((r) => r.data),
  task: (id) => http.get(`/tasks/${id}`).then((r) => r.data),
  createTask: (body) => http.post('/tasks', body).then((r) => r.data),
  updateTask: (id, body) => http.put(`/tasks/${id}`, body).then((r) => r.data),
  deleteTask: (id) => http.delete(`/tasks/${id}`).then((r) => r.data),
  startTask: (id) => http.post(`/tasks/${id}/start`).then((r) => r.data),
  stopTask: (id) => http.post(`/tasks/${id}/stop`).then((r) => r.data),
  taskYaml: (id) => http.get(`/tasks/${id}/yaml`).then((r) => r.data),
  taskRuns: (id) => http.get(`/tasks/${id}/runs`).then((r) => r.data),
  taskProgress: (id) => http.get(`/tasks/${id}/progress`).then((r) => r.data),
  appendTables: (id, body) => http.post(`/tasks/${id}/append`, body).then((r) => r.data),
  appendStatus: (id) => http.get(`/tasks/${id}/append/status`).then((r) => r.data),
  cancelAppend: (id) => http.post(`/tasks/${id}/append/cancel`).then((r) => r.data),
  taskDdl: (id) => http.get(`/tasks/${id}/ddl-events`).then((r) => r.data),
}
