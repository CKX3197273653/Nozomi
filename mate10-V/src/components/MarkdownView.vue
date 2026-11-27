<script setup>
/**
 * Markdown 渲染组件 —— Agent.vue / QA.vue 共用
 *
 * 为什么不是直接在模板里写 v-html="renderMarkdown(text)":
 *   QA 页是【逐 token】流式,模板里每次渲染都会跑一遍 markdown-it + DOMPurify。
 *   一段 800 字的回答 = 800 次解析,主线程被打满,输入框都会卡。
 *   这里把渲染从"每次 setData"解耦成"节流到 ~90ms",肉眼无差别,CPU 降一个数量级。
 *
 * 为什么节流还要读 props.text 而不是缓存参数:
 *   定时器触发时可能已经又累积了 10 个 token,读最新的才不会漏最后几个字。
 */
import { ref, watch, nextTick, onBeforeUnmount } from 'vue'
import { renderMarkdown } from '@/utils/markdown'
import { renderCharts, disposeCharts } from '@/utils/chart'

const props = defineProps({
  text: { type: String, default: '' },
  // 0 = 不节流(Agent 页只推一次全量,不需要); >0 = 节流间隔 ms
  throttle: { type: Number, default: 90 },
  // 流式进行中: 图表必须等到流结束再画。
  // 两个理由: ① 半截 JSON 解析必然失败, 图会一闪一闪; ② 每 90ms 重建一次 canvas 明显掉帧。
  live: { type: Boolean, default: false }
})

const rootEl = ref(null)
const html = ref('')
let timer = null
let lastAt = 0
let charts = []

function disposeAll() {
  disposeCharts(charts)
  charts = []
}

function paint() {
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
  // 必须先销毁实例再换 DOM: v-html 会把整片节点替换掉,
  // ECharts 实例仍挂在内部注册表里 → 不 dispose 就是内存泄漏(每轮渲一遍多一批)。
  disposeAll()
  html.value = renderMarkdown(props.text)

  if (props.live) return
  nextTick(() => {
    if (!rootEl.value) return
    charts = renderCharts(rootEl.value)
  })
}

watch(
  () => props.text,
  () => {
    if (!props.throttle) {
      paint()
      return
    }
    const wait = props.throttle - (Date.now() - lastAt)
    if (wait <= 0) {
      lastAt = Date.now()
      paint()
      return
    }
    // 已排队就不再排, 否则令牌一快就排出一长串定时器
    if (!timer) {
      timer = setTimeout(() => {
        timer = null
        lastAt = Date.now()
        paint()
      }, wait)
    }
  },
  { immediate: true }
)

// 流一结束立刻出图, 不等节流
watch(() => props.live, (live) => {
  if (!live) paint()
})

// 组件卸载(切页/清空对话)时清掉待执行的回调, 否则会对已销毁的 ref 赋值
onBeforeUnmount(() => {
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
  disposeAll()
})
</script>

<template>
  <div ref="rootEl" class="md-body" v-html="html"></div>
</template>