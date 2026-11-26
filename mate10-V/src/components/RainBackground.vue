<template>
  <div class="rain-bg" :style="{ opacity }" aria-hidden="true">
    <!-- 大面积环境光晕 -->
    <div class="glow glow-a"></div>
    <div class="glow glow-b"></div>
    <div class="glow glow-c"></div>
    <!-- 雨丝 + 光点（canvas） -->
    <canvas ref="canvasRef"></canvas>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'

const props = defineProps({
  // 整体不透明度
  opacity: { type: [Number, String], default: 1 },
  // 粒子密度系数
  density: { type: [Number, String], default: 1 }
})

const canvasRef = ref(null)

let ctx = null
let canvas = null
let rafId = null
let rains = []
let dots = []
let dpr = 1

const RAIN_COLOR = '0, 148, 122'    // 主色
const ACCENT_COLOR = '126, 226, 180'    // 点缀

function initCanvas() {
  canvas = canvasRef.value
  ctx = canvas.getContext('2d')
  dpr = Math.min(window.devicePixelRatio || 1, 2)
  resize()
  window.addEventListener('resize', resize)
  document.addEventListener('visibilitychange', onVisibility)
  spawn()
  loop()
}

function resize() {
  const parent = canvas.parentElement
  const w = parent.clientWidth
  const h = parent.clientHeight
  if (!w || !h) return
  dpr = Math.min(window.devicePixelRatio || 1, 2)
  canvas.width = w * dpr
  canvas.height = h * dpr
  canvas.style.width = `${w}px`
  canvas.style.height = `${h}px`
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  spawn()
}

// 按面积生成雨丝与光点
function spawn() {
  const parent = canvas.parentElement
  const w = parent.clientWidth
  const h = parent.clientHeight
  if (!w || !h) return
  const area = w * h
  const k = Number(props.density) || 1

  // 雨丝：细长线段，快速斜向下落
  const rainCount = Math.round((area / 7000) * k)
  rains = Array.from({ length: rainCount }, () => newRain(w, h, true))

  // 光点：缓慢漂移 + 呼吸闪烁
  const dotCount = Math.round((area / 23000) * k)
  dots = Array.from({ length: dotCount }, () => newDot(w, h))
}

function newRain(w, h, init = false) {
  const len = 10 + Math.random() * 26
  return {
    x: Math.random() * w,
    y: init ? Math.random() * h : -len - Math.random() * 80,
    len,
    speed: 7 + Math.random() * 3,          // 下落速度
    drift: 0.6 + Math.random() * 2,      // 水平漂移（形成斜雨）
    alpha: 0.18 + Math.random() * 5,
    width: Math.random() < 0.75 ? 1 : 1.6,
    gold: Math.random() < 0.3              // 三成雨丝偏色
  }
}

function newDot(w, h) {
  const size = 1.5 + Math.random() * 5
  return {
    x: Math.random() * w,
    y: Math.random() * h,
    size,
    baseAlpha: 0.15 + Math.random() * 0.45,
    phase: Math.random() * Math.PI * 2,    // 闪烁相位
    twinkle: 0.5 + Math.random() * 1.4,    // 闪烁速度
    driftX: (Math.random() - 0.5) * 0.22,  // 缓慢漂移
    driftY: (Math.random() - 0.5) * 0.18,
    gold: Math.random() < 0.4
  }
}

function loop() {
  rafId = requestAnimationFrame(loop)
  const parent = canvas.parentElement
  const w = parent.clientWidth
  const h = parent.clientHeight
  ctx.clearRect(0, 0, w, h)

  //  雨丝 
  for (let i = 0; i < rains.length; i++) {
    const r = rains[i]
    r.x += r.drift
    r.y += r.speed
    if (r.y > h + r.len || r.x > w + 40) {
      rains[i] = newRain(w, h)
      continue
    }
    const color = r.gold ? ACCENT_COLOR : RAIN_COLOR
    const grad = ctx.createLinearGradient(r.x, r.y, r.x - r.drift * 2.2, r.y - r.len)
    grad.addColorStop(0, `rgba(${color}, ${r.alpha})`)
    grad.addColorStop(1, `rgba(${color}, 0)`)
    ctx.strokeStyle = grad
    ctx.lineWidth = r.width
    ctx.beginPath()
    ctx.moveTo(r.x, r.y)
    ctx.lineTo(r.x - r.drift * 2.2, r.y - r.len)
    ctx.stroke()
  }

  //  悬浮光点（径向渐变 + 呼吸闪烁） 
  const t = performance.now() / 1000
  for (const d of dots) {
    d.x += d.driftX
    d.y += d.driftY
    // 漂出边界后从对侧回归
    if (d.x < -20) d.x = w + 20
    if (d.x > w + 20) d.x = -20
    if (d.y < -20) d.y = h + 20
    if (d.y > h + 20) d.y = -20

    const alpha = d.baseAlpha * (0.55 + 0.45 * Math.sin(t * d.twinkle + d.phase))
    const color = d.gold ? ACCENT_COLOR : RAIN_COLOR
    const radius = d.size * 4.5
    const grad = ctx.createRadialGradient(d.x, d.y, 0, d.x, d.y, radius)
    grad.addColorStop(0, `rgba(${color}, ${alpha})`)
    grad.addColorStop(0.35, `rgba(${color}, ${alpha * 0.35})`)
    grad.addColorStop(1, `rgba(${color}, 0)`)
    ctx.fillStyle = grad
    ctx.beginPath()
    ctx.arc(d.x, d.y, radius, 0, Math.PI * 2)
    ctx.fill()
    // 亮芯
    ctx.fillStyle = `rgba(206, 255, 240, ${alpha})`
    ctx.beginPath()
    ctx.arc(d.x, d.y, d.size * 0.45, 0, Math.PI * 2)
    ctx.fill()
  }
}

function onVisibility() {
  if (document.hidden) {
    if (rafId) { cancelAnimationFrame(rafId); rafId = null }
  } else if (!rafId) {
    loop()
  }
}

onMounted(initCanvas)

onBeforeUnmount(() => {
  if (rafId) cancelAnimationFrame(rafId)
  window.removeEventListener('resize', resize)
  document.removeEventListener('visibilitychange', onVisibility)
})
</script>

<style scoped>
.rain-bg {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  z-index: 0;
}
.rain-bg canvas {
  position: absolute;
  inset: 0;
  display: block;
}
/* 大面积环境光晕 */
.glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(10px);
}
.glow-a {
  width: 55%;
  height: 60%;
  left: -12%;
  top: -18%;
  background: radial-gradient(closest-side, rgba(0, 102, 94, 0.22), transparent);
}
.glow-b {
  width: 48%;
  height: 55%;
  right: -10%;
  bottom: -16%;
  background: radial-gradient(closest-side, rgba(0, 148, 122, 0.15), transparent);
}
.glow-c {
  width: 30%;
  height: 35%;
  right: 16%;
  top: 8%;
  background: radial-gradient(closest-side, rgba(126, 226, 180, 0.10), transparent);
}
</style>
