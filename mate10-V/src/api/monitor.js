import request from '@/utils/request'

//系统运行监控汇总
export function getMonitorSummary() {
  return request.get('/api/monitor/summary')
}
