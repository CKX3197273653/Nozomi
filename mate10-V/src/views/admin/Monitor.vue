<script setup>
import { ref, onMounted, onBeforeUnmount, nextTick } from 'vue'
import * as echarts from 'echarts'
import { getMonitorSummary } from '@/api/monitor'

//  统计卡 
const cardData = ref([
  { title: '运行时长',  icon: 'Timer',        color: '#4a9eff', value: '—', unit: '',  sub: '自 JVM 启动' },
  { title: '进程 CPU',  icon: 'Cpu',          color: '#67c23a', value: '—', unit: '%', sub: '系统 CPU —' },
  { title: '堆内存',    icon: 'DataAnalysis', color: '#e6a23c', value: '—', unit: '%', sub: '已用 — / 上限 —' },
  { title: 'JVM 线程',  icon: 'Operation',    color: '#36cfc9', value: '—', unit: '个', sub: '峰值 —，守护 —' },
  { title: '数据库连接', icon: 'Coin',         color: '#a78bfa', value: '—', unit: '',  sub: '活跃 / 空闲（等待 —）' },
  { title: 'HTTP 请求总数', icon: 'Connection', color: '#f56c6c', value: '—', unit: '次', sub: '启动以来有效请求' }
])

//  实时状态 
const REFRESH_MS = 5000
const MAX_POINTS = 60            // 趋势图滚动窗口：60 个采样点 ≈ 5 分钟
const liveOk = ref(true)
const refreshing = ref(false)
const lastRefresh = ref('—')
let pollTimer = null

//  图表 
const trendChartRef = ref(null)
const httpChartRef = ref(null)
let trendChart = null
let httpChart = null

// 趋势采样缓冲（前端滚动窗口，长期趋势由 Prometheus + Grafana 负责）
const trendPoints = ref([])

//  工具函数 
const fmtPercent = (ratio) => ratio < 0 ? '—' : Math.round(ratio * 1000) / 10
const fmtBytes = (bytes) => {
  if (bytes < 0) return '—'
  const mb = bytes / 1048576
  return mb >= 1024 ? (mb / 1024).toFixed(1) + 'GB' : Math.round(mb) + 'MB'
}
const nowLabel = () => new Date().toLocaleTimeString('zh-CN', { hour12: false })

//  图表初始化 
const initTrendChart = () => {
  if (!trendChartRef.value) return
  trendChart = echarts.init(trendChartRef.value)
  trendChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['堆内存使用率', '进程 CPU'], textStyle: { color: '#a0a0a0' }, top: '5px' },
    grid: { left: '3%', right: '4%', bottom: '-1%', containLabel: true },
    xAxis: {
      type: 'category',
      data: [],
      axisLine: { lineStyle: { color: '#a0a0a0' } },
      axisLabel: { color: '#a0a0a0' }
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      axisLabel: { color: '#a0a0a0', formatter: '{value}%' },
      splitLine: { lineStyle: { color: 'rgba(255,255,255,0.05)' } }
    },
    series: [
      {
        name: '堆内存使用率',
        type: 'line',
        smooth: true,
        showSymbol: false,
        data: [],
        itemStyle: { color: '#4a9eff' },
        areaStyle: { color: 'rgba(74, 158, 255, 0.2)' }
      },
      {
        name: '进程 CPU',
        type: 'line',
        smooth: true,
        showSymbol: false,
        data: [],
        itemStyle: { color: '#e6a23c' },
        areaStyle: { color: 'rgba(230, 162, 60, 0.2)' }
      }
    ]
  })
}

const initHttpChart = () => {
  if (!httpChartRef.value) return
  httpChart = echarts.init(httpChartRef.value)
  httpChart.setOption({
    tooltip: {
      trigger: 'item',
      formatter: (p) => {
        const it = (httpItems.value || [])[p.dataIndex] || {}
        return `${p.name}<br/>请求次数：${it.count}<br/>平均耗时：${it.avgMs}ms　最大：${it.maxMs}ms` +
            (it.errorCount > 0 ? `<br/><span style="color:#f56c6c">5xx 错误：${it.errorCount}</span>` : '')
      }
    },
    grid: { left: '3%', right: '8%', containLabel: true },
    xAxis: {
      type: 'value',
      axisLine: { lineStyle: { color: '#a0a0a0' } },
      axisLabel: { color: '#a0a0a0' },
      splitLine: { lineStyle: { color: 'rgba(255,255,255,0.05)' } }
    },
    yAxis: {
      type: 'category',
      inverse: true,
      data: [],
      axisLine: { lineStyle: { color: '#a0a0a0' } },
      axisLabel: {
        color: '#a0a0a0',
        formatter: (v) => v.length > 26 ? v.slice(0, 26) + '…' : v
      }
    },
    series: [{
      name: '请求次数',
      type: 'bar',
      data: [],
      itemStyle: { color: '#36cfc9', borderRadius: [0, 4, 4, 0] }
    }]
  })
}

//  数据加载 
const httpItems = ref([])

const applySummary = (d) => {
  const c = cardData.value
  // 运行时长
  if (d.uptime) {
    c[0].value = d.uptime.human || '—'
    c[0].unit = ''
  }
  // CPU
  if (d.cpu) {
    c[1].value = fmtPercent(d.cpu.process)
    c[1].sub = `系统 CPU ${fmtPercent(d.cpu.system)}%`
  }
  // 内存
  if (d.memory) {
    c[2].value = d.memory.heapPercent >= 0 ? d.memory.heapPercent : '—'
    c[2].sub = `已用 ${fmtBytes(d.memory.heapUsed)} / 上限 ${fmtBytes(d.memory.heapMax)}`
  }
  // 线程
  if (d.threads) {
    c[3].value = d.threads.live >= 0 ? d.threads.live : '—'
    c[3].sub = `峰值 ${d.threads.peak >= 0 ? d.threads.peak : '—'}，守护 ${d.threads.daemon >= 0 ? d.threads.daemon : '—'}`
  }
  // 数据库连接池
  if (d.dbPool) {
    c[4].value = `${d.dbPool.active >= 0 ? d.dbPool.active : '—'} / ${d.dbPool.idle >= 0 ? d.dbPool.idle : '—'}`
    c[4].sub = `活跃 / 空闲（等待 ${d.dbPool.pending >= 0 ? d.dbPool.pending : '—'}）`
  }
  // HTTP 接口
  if (d.http) {
    c[5].value = d.http.totalCount >= 0 ? d.http.totalCount : '—'
    const items = d.http.top || []
    httpItems.value = items
    httpChart && httpChart.setOption({
      yAxis: { data: items.map(it => `${it.method} ${it.uri}`) },
      series: [{ data: items.map(it => it.count) }]
    })
  }
  // 趋势采样
  if (d.memory && d.cpu) {
    trendPoints.value.push({
      time: nowLabel(),
      heap: d.memory.heapPercent >= 0 ? d.memory.heapPercent : 0,
      cpu: d.cpu.process >= 0 ? fmtPercent(d.cpu.process) : 0
    })
    if (trendPoints.value.length > MAX_POINTS) {
      trendPoints.value.shift()
    }
    const pts = trendPoints.value
    trendChart && trendChart.setOption({
      xAxis: { data: pts.map(p => p.time) },
      series: [
        { data: pts.map(p => p.heap) },
        { data: pts.map(p => p.cpu) }
      ]
    })
  }
}

const fetchData = async () => {
  if (refreshing.value) return
  refreshing.value = true
  try {
    const res = await getMonitorSummary()
    applySummary(res.data || {})
    liveOk.value = true
    lastRefresh.value = nowLabel()
  } catch (e) {
    // 轮询失败静默处理：仅切换状态灯，等待下一次自动重试
    liveOk.value = false
  } finally {
    refreshing.value = false
  }
}

//  窗口自适应 
const handleResize = () => {
  trendChart && trendChart.resize()
  httpChart && httpChart.resize()
}

//  生命周期 
onMounted(async () => {
  await nextTick()          // 等待 DOM 渲染完成
  initTrendChart()
  initHttpChart()
  await fetchData()         // 先拉一次数据，再进入轮询
  pollTimer = setInterval(fetchData, REFRESH_MS)
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
  window.removeEventListener('resize', handleResize)
  trendChart && trendChart.dispose()
  httpChart && httpChart.dispose()
})
</script>

<template>
  <div class="monitor">
    <!--页面标题-->
    <div class="page-header">
      <h2>系统监控</h2>
      <p class="page-desc">JVM / 接口运行状态实时总览，长期趋势由 Prometheus + Grafana 存储分析</p>
    </div>

    <!--实时状态条-->
    <div class="monitor-status tech-card">
      <span class="live-dot" :class="{ off: !liveOk }"></span>
      <span class="status-text">{{ liveOk ? '实时刷新中（每 5 秒采样）' : '刷新异常，将自动重试' }}</span>
      <span class="status-time">最近刷新：{{ lastRefresh }}</span>
      <el-button size="small" :loading="refreshing" @click="fetchData">手动刷新</el-button>
    </div>

    <!--数据卡片区域-->
    <div class="card-row">
      <div v-for="(card, idx) in cardData" :key="card.title" class="data-card" :style="{ '--card-color': card.color }">
        <span class="card-index">{{ String(idx + 1).padStart(2, '0') }}</span>
        <div class="card-icon-wrap">
          <el-icon class="card-icon"><component :is="card.icon"/></el-icon>
        </div>
        <div class="card-info">
          <div class="card-value">
            {{ card.value }}<span class="card-unit">{{ card.unit }}</span>
          </div>
          <div class="card-label">{{ card.title }}</div>
          <div class="card-sub">{{ card.sub }}</div>
        </div>
      </div>
    </div>

    <!--图表区域-->
    <div class="chart-row">
      <div class="chart-card tech-card" style="--card-color: #4a9eff">
        <div class="card-title">堆内存 &amp; CPU 实时趋势（近 5 分钟）</div>
        <div ref="trendChartRef" class="chart-box"></div>
      </div>
      <div class="chart-card tech-card" style="--card-color: #36cfc9">
        <div class="card-title">HTTP 接口调用 Top10（按请求次数）</div>
        <div ref="httpChartRef" class="chart-box"></div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.monitor {
  color: #e0e7ff;
}
/* 页面标题 */
.page-header {
  margin-bottom: 20px;
}
.page-header h2 {
  font-size: 24px;
  font-weight: 700;
  background: linear-gradient(90deg, #60a5fa 0%, #a78bfa 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  margin: 0 0 8px 0;
  letter-spacing: 0.5px;
  filter: drop-shadow(0 0 12px rgba(96, 165, 250, 0.35));
}
.page-desc {
  font-size: 13px;
  color: #94a3b8;
  margin: 0;
}

/* 实时状态条 */
.monitor-status {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 18px;
  margin-bottom: 20px;
  border-radius: 12px;
}
.status-text {
  font-size: 13px;
  color: #c7d2fe;
}
.status-time {
  flex: 1;
  font-size: 12px;
  color: #64748b;
}
.live-dot {
  width: 8px; height: 8px;
  border-radius: 50%;
  background: #67c23a;
  box-shadow: 0 0 8px #67c23a;
  animation: live-pulse 1.6s ease-in-out infinite;
}
.live-dot.off {
  background: #f56c6c;
  box-shadow: 0 0 8px #f56c6c;
  animation: none;
}
@keyframes live-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.35; }
}

/* ========== 6 个数据卡片（与仪表盘同款科技感玻璃卡） ========== */
.card-row {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 18px;
  margin-bottom: 24px;
}
.data-card {
  --card-color: #60a5fa;
  position: relative;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px 20px;
  min-height: 96px;
  background: linear-gradient(145deg, rgba(15, 30, 70, 0.88) 0%, rgba(10, 22, 54, 0.92) 100%);
  border: 1px solid rgba(74, 158, 255, 0.24);
  border-radius: 14px;
  box-shadow:
      0 0 0 1px rgba(74, 158, 255, 0.08) inset,
      0 4px 22px rgba(0, 0, 0, 0.45),
      0 0 36px rgba(59, 130, 246, 0.1);
  overflow: hidden;
  transition: all 0.35s ease;
}
.data-card::before {
  content: '';
  position: absolute;
  left: 0; top: 0; bottom: 0;
  width: 3px;
  background: linear-gradient(180deg, var(--card-color, #60a5fa) 0%, rgba(59, 130, 246, 0) 100%);
  box-shadow: 0 0 12px var(--card-color, #60a5fa);
}
.data-card::after {
  content: '';
  position: absolute;
  right: -40px; top: -40px;
  width: 140px; height: 140px;
  border-radius: 50%;
  background: radial-gradient(circle, color-mix(in srgb, var(--card-color) 22%, transparent) 0%, transparent 70%);
  pointer-events: none;
}
.data-card:hover {
  border-color: rgba(125, 180, 255, 0.5);
  box-shadow:
      0 0 0 1px rgba(125, 180, 255, 0.22) inset,
      0 6px 32px rgba(0, 0, 0, 0.55),
      0 0 56px color-mix(in srgb, var(--card-color) 22%, transparent);
  transform: translateY(-2px);
}
.card-index {
  position: absolute;
  right: 14px; top: 10px;
  font-size: 12px;
  color: rgba(147, 197, 253, 0.45);
  font-weight: 600;
  letter-spacing: 0.5px;
  z-index: 2;
}
.card-icon-wrap {
  width: 52px; height: 52px;
  flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  border-radius: 14px;
  background: linear-gradient(145deg, color-mix(in srgb, var(--card-color, #60a5fa) 22%, transparent), rgba(15, 30, 70, 0.8));
  border: 1px solid color-mix(in srgb, var(--card-color, #60a5fa) 40%, transparent);
  box-shadow:
      0 0 0 1px color-mix(in srgb, var(--card-color, #60a5fa) 15%, transparent) inset,
      0 3px 14px color-mix(in srgb, var(--card-color, #60a5fa) 25%, transparent);
}
.card-icon {
  font-size: 24px;
  color: var(--card-color, #60a5fa);
  filter: drop-shadow(0 0 6px color-mix(in srgb, var(--card-color, #60a5fa) 50%, transparent));
}
.card-info { flex: 1; position: relative; z-index: 2; min-width: 0; }
.card-value {
  font-size: 26px;
  font-weight: 700;
  color: #ffffff;
  line-height: 1.1;
  letter-spacing: 0.5px;
  text-shadow: 0 0 14px rgba(96, 165, 250, 0.4);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.card-unit {
  font-size: 14px;
  font-weight: 400;
  color: #93c5fd;
  margin-left: 5px;
}
.card-label {
  font-size: 13px;
  color: #94a3b8;
  margin-top: 5px;
  letter-spacing: 0.3px;
}
.card-sub {
  font-size: 11px;
  color: #64748b;
  margin-top: 3px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ========== 图表区域 ========== */
.chart-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
  margin-bottom: 24px;
}
/* 图表卡与仪表盘同款玻璃质感：左侧主题色光条 + 右上角光斑 + 悬停上浮发光 */
.chart-card {
  --card-color: #60a5fa;
  position: relative;
  overflow: hidden;
  padding: 18px !important;
  transition: all 0.35s ease;
}
.chart-card::before {
  content: '';
  position: absolute;
  left: 0; top: 0; bottom: 0;
  width: 3px;
  background: linear-gradient(180deg, var(--card-color) 0%, rgba(59, 130, 246, 0) 100%);
  box-shadow: 0 0 12px var(--card-color);
}
.chart-card::after {
  content: '';
  position: absolute;
  right: -40px; top: -40px;
  width: 140px; height: 140px;
  border-radius: 50%;
  background: radial-gradient(circle, color-mix(in srgb, var(--card-color) 20%, transparent) 0%, transparent 70%);
  pointer-events: none;
}
.chart-card:hover {
  border-color: rgba(125, 180, 255, 0.5);
  box-shadow:
      0 0 0 1px rgba(125, 180, 255, 0.22) inset,
      0 6px 32px rgba(0, 0, 0, 0.55),
      0 0 56px color-mix(in srgb, var(--card-color) 22%, transparent);
  transform: translateY(-2px);
}
.chart-box {
  width: 100%;
  height: 320px;
}

/* 响应式：小屏幕降列数 */
@media (max-width: 1400px) {
  .card-row {
    grid-template-columns: repeat(3, 1fr);
  }
}
@media (max-width: 1200px) {
  .chart-row {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 900px) {
  .card-row {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
