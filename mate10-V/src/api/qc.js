import request from '@/utils/request'

//  报告管理 

/** 分页查询报告列表 */
export function getReportPage(params) {
  return request.get('/api/qc/report/page', { params })
}

/** 查询报告详情 */
export function getReportById(id) {
  return request.get(`/api/qc/report/${id}`)
}

/** 归档分页（只含已归档，ADMIN） */
export function getArchivedPage(params) {
  return request.get('/api/qc/report/archived/page', { params })
}

/** 归档单详情（含归档人用户名，ADMIN） */
export function getArchivedById(id) {
  return request.get(`/api/qc/report/archived/${id}`)
}

/** 上传质检报告文件 */
export function uploadReport(formData) {
  return request.post('/api/qc/report/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/** 从文件识别头部字段：同步解析、只读不写（临时文件服务端用完即删） */
export function parseReportPreview(formData) {
  return request.post('/api/qc/report/parse-preview', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 60000
  })
}

/** 手工填表建单（无源文件，创建即 COMPLETED） */
export function createManualReport(data) {
  return request.post('/api/qc/report/manual', data)
}

/** 更新报告状态 */
export function updateReportStatus(id, status) {
  return request.put(`/api/qc/report/${id}/status`, null, { params: { status } })
}

/** 归档报告（软删除：编号仍被占用，可恢复） */
export function deleteReport(id) {
  return request.delete(`/api/qc/report/${id}`)
}

/** 取消归档（恢复） */
export function unarchiveReport(id) {
  return request.put(`/api/qc/report/${id}/unarchive`)
}

/** 彻底删除（物理删除，编号释放，不可恢复） */
export function purgeReport(id) {
  return request.delete(`/api/qc/report/${id}/purge`)
}

/** 根因分析 - 读档案(GET,不触发AI) */
export function getRootCause(id) {
  return request.get(`/api/qc/report/${id}/root-cause`)
}
/** 根因分析 - 触发分析(POST,overwrite=true覆盖重跑) */
export function triggerRootCause(id, overwrite = false) {
  return request.post(`/api/qc/report/${id}/root-cause`, null, {
    params: { overwrite },
    timeout: 120000
  })
}

//  趋势统计 

/** 仪表盘概览 */
export function getReportOverview() {
  return request.get('/api/qc/report/stats/overview')
}

/** 按时间趋势统计 */
export function getTrendStats(days = 7) {
  return request.get('/api/qc/report/stats/trend', { params: { days } })
}

/** 按产线统计 */
export function getProductionLineStats() {
  return request.get('/api/qc/report/stats/production-line')
}

/** 按产品批次统计 */
export function getProductBatchStats(limit = 10) {
  return request.get('/api/qc/report/stats/product-batch', { params: { limit } })
}

//  缺陷管理 

/** 根据报告ID查缺陷列表 */
export function getDefectsByReportId(reportId) {
  return request.get(`/api/qc/defect/report/${reportId}`)
}

/** 缺陷类型统计 */
export function getDefectTypeStats() {
  return request.get('/api/qc/defect/stats/type')
}

/** 缺陷严重程度统计 */
export function getDefectSeverityStats() {
  return request.get('/api/qc/defect/stats/severity')
}

/** 人工确认缺陷 */
export function confirmDefect(id) {
  return request.put(`/api/qc/defect/${id}/confirm`)
}
/** 批次号/生产线 模糊查询 */
export function searchDefects(params){
  return request.get('/api/qc/defect/search',{params})
}
/** 3D可视化数据 */
export function getDefects3D(reportId) {
  return request.get(`/api/qc/defect/3d/${reportId}`)
}

//  生产参数 

/** 根据报告ID查生产参数 */
export function getParamByReportId(reportId) {
  return request.get(`/api/qc/param/report/${reportId}`)
}


/** 导出报告 PDF（统一模板）。reportNo 是业务编号，不需要查 id */
export async function exportReportPdf(reportNo) {
  const token = localStorage.getItem('token')
  const resp = await fetch(`/api/qc/report/${encodeURIComponent(reportNo)}/pdf`, {
    headers: { 'Authorization': 'Bearer ' + token }
  })

  const type = resp.headers.get('content-type') || ''
  // 成功=application/pdf;后端异常=真 404 + {code,msg} JSON
  if (!resp.ok || !type.includes('application/pdf')) {
    let msg = '导出失败'
    try {
      const data = await resp.json()
      msg = data?.msg || msg
    } catch (_) { /* 不是 JSON 就用默认文案 */ }
    throw new Error(msg)
  }

  const blob = await resp.blob()
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = reportNo + '.pdf'
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}