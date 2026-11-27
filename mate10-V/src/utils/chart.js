/**
 * chart 代码块 → ECharts 图表
 *
 * 设计前提（2026-11-27 定）：**前端绝不猜图**。
 *   模型显式输出 ```chart 块才画，没写就一律当普通内容。
 *
 * 为什么用「轻量 spec」而不是直接给 ECharts option：
 *   模型很容易输出 formatter: function(p){...} 这种 JS 函数 → JSON.parse 必失败；
 *   option 的结构又太自由（dataset/graphic/renderItem），出错方式不可枚举。
 *   这里只接受 {type, title, unit, categories, series}，字段类型写死，白名单校验。
 */
import * as echarts from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TitleComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'

// 按需注册：不引全量 echarts（那是 1.1MB），这里只带三种图 + 必要组件
echarts.use([BarChart, LineChart, PieChart, GridComponent, LegendComponent, TitleComponent, TooltipComponent, CanvasRenderer])

const MAX_POINTS = 50
const ALLOWED_TYPES = ['bar', 'line', 'pie']
const PALETTE = ['#4a9eff', '#6ee7b7', '#fbbf24', '#f87171', '#a78bfa', '#38bdf8', '#fb923c']
const TOOLTIP_STYLE = {
  backgroundColor: 'rgba(20,25,35,0.95)',
  borderColor: 'rgba(74,158,255,0.35)',
  textStyle: { color: '#e0e6f0', fontSize: 12 }
}

function fmtValue(v, unit) {
  return unit ? v + ' ' + unit : String(v)
}

/**
 * 校验并规整 spec。
 * 返回 { ok: true, spec, warnings } 或 { ok: false, error }
 */
export function normalizeSpec(raw) {
  let parsed
  try {
    parsed = JSON.parse(raw)
  } catch (e) {
    return { ok: false, error: '数据不是合法 JSON（' + e.message + '）' }
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return { ok: false, error: '数据必须是 JSON 对象' }
  }

  const type = String(parsed.type || '').toLowerCase()
  if (!ALLOWED_TYPES.includes(type)) {
    return { ok: false, error: '不支持的 type「' + (parsed.type ?? '空') + '」，仅支持 bar / line / pie' }
  }

  const rawCategories = Array.isArray(parsed.categories) ? parsed.categories : []
  if (!rawCategories.length) {
    return { ok: false, error: '缺少 categories（横轴类目）' }
  }
  if (!Array.isArray(parsed.series) || !parsed.series.length) {
    return { ok: false, error: '缺少 series（数值序列）' }
  }

  const warnings = []
  const categories = rawCategories.slice(0, MAX_POINTS).map(v => String(v))
  const series = []
  for (const s of parsed.series) {
    const name = String(s?.name ?? '数值')
    const nums = (Array.isArray(s?.data) ? s.data : [])
      .slice(0, MAX_POINTS)
      .map(v => Number(v))
      .filter(v => Number.isFinite(v))
    if (nums.length) series.push({ name, data: nums })
  }
  if (!series.length) {
    return { ok: false, error: 'series.data 里没有有效数字' }
  }
  if (rawCategories.length > MAX_POINTS) {
    warnings.push('仅显示前 ' + MAX_POINTS + ' 项（共 ' + rawCategories.length + ' 项）')
  }
  if (series.some(s => s.data.length !== categories.length)) {
    warnings.push('categories 与 data 长度不一致，缺失处按 0 处理')
  }

  return {
    ok: true,
    warnings,
    spec: {
      type,
      title: parsed.title ? String(parsed.title) : '',
      unit: parsed.unit ? String(parsed.unit) : '',
      categories,
      series
    }
  }
}

function axisCommon(unit) {
  return {
    axisLine: { lineStyle: { color: 'rgba(255,255,255,0.15)' } },
    axisLabel: { color: '#96a2bd', fontSize: 11, formatter: unit ? (v) => fmtValue(v, unit) : undefined },
    splitLine: { lineStyle: { color: 'rgba(255,255,255,0.06)' } }
  }
}

function buildOption(s) {
  const title = s.title
    ? { text: s.title, left: 'left', top: 0, textStyle: { color: '#cfe0ff', fontSize: 13, fontWeight: 600 } }
    : undefined
  const hasLegend = s.type === 'pie' || s.series.length > 1

  if (s.type === 'pie') {
    return {
      color: PALETTE,
      backgroundColor: 'transparent',
      title,
      tooltip: { trigger: 'item', ...TOOLTIP_STYLE, valueFormatter: (v) => fmtValue(v, s.unit) },
      legend: { bottom: 0, textStyle: { color: '#96a2bd', fontSize: 11 }, itemWidth: 10, itemHeight: 10 },
      series: [{
        type: 'pie',
        radius: ['38%', '60%'],
        center: ['50%', s.title ? '54%' : '50%'],
        itemStyle: { borderColor: '#151a24', borderWidth: 2 },
        label: { color: '#c8d3e8', fontSize: 11, formatter: '{b}\n{d}%' },
        data: s.categories.map((c, i) => ({ name: c, value: s.series[0].data[i] ?? 0 }))
      }]
    }
  }

  const top = s.title ? (hasLegend ? 50 : 34) : (hasLegend ? 30 : 12)
  return {
    color: PALETTE,
    backgroundColor: 'transparent',
    title,
    tooltip: { trigger: 'axis', ...TOOLTIP_STYLE, valueFormatter: (v) => fmtValue(v, s.unit) },
    legend: hasLegend
      ? { top: s.title ? 22 : 0, right: 0, textStyle: { color: '#96a2bd', fontSize: 11 }, itemWidth: 10, itemHeight: 10 }
      : undefined,
    grid: { left: 6, right: 14, top, bottom: 4, containLabel: true },
    xAxis: {
      type: 'category',
      data: s.categories,
      ...axisCommon(''),
      splitLine: { show: false },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      ...axisCommon(s.unit),
      axisLine: { show: false },
      axisTick: { show: false }
    },
    series: s.series.map(se => ({
      name: se.name,
      type: s.type,
      data: se.data,
      smooth: s.type === 'line',
      symbolSize: 6,
      barMaxWidth: 26,
      itemStyle: s.type === 'bar' ? { borderRadius: [3, 3, 0, 0] } : undefined
    }))
  }
}

/**
 * 把 root 里所有 ```chart 代码块渲染成图表。
 * 返回 ECharts 实例数组 —— 调用方必须在替换 DOM 前 dispose，否则实例泄漏。
 *
 * 失败时不抛异常、不隐藏内容：保留原代码块 + 追加一行说明。
 */
export function renderCharts(root) {
  const instances = []
  if (!root) return instances

  const codes = root.querySelectorAll('pre > code.language-chart')
  codes.forEach(code => {
    const pre = code.parentElement
    const result = normalizeSpec((code.textContent || '').trim())

    if (!result.ok) {
      const tip = document.createElement('div')
      tip.className = 'md-chart-error'
      tip.textContent = '⚠ 图表未渲染：' + result.error
      pre.insertAdjacentElement('afterend', tip)
      return
    }

    const box = document.createElement('div')
    box.className = 'md-chart'
    box.style.height = (result.spec.type === 'pie' ? 250 : 270) + 'px'
    pre.replaceWith(box)

    try {
      const chart = echarts.init(box, null, { renderer: 'canvas' })
      chart.setOption(buildOption(result.spec))
      instances.push(chart)

      if (result.warnings.length) {
        const note = document.createElement('div')
        note.className = 'md-chart-note'
        note.textContent = result.warnings.join('；')
        box.insertAdjacentElement('afterend', note)
      }
    } catch (e) {
      // 兜底：ECharts 自身出错也要让用户看到原文，而不是一块空白
      const tip = document.createElement('div')
      tip.className = 'md-chart-error'
      tip.textContent = '⚠ 图表渲染失败：' + (e && e.message ? e.message : String(e))
      box.replaceWith(tip)
    }
  })

  return instances
}

export function disposeCharts(instances) {
  if (!instances) return
  for (const c of instances) {
    try {
      c.dispose()
    } catch (e) {
      // 元素已从 DOM 移除时 dispose 仍可能抛错，忽略即可
    }
  }
}