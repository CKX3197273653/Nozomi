<template>
  <div class="engine-wrapper">
    <div ref="engineContainer" class="engine-container" @pointermove="onPointerMove" @pointerleave="onPointerLeave"></div>

    <!-- 标题角标 -->
    <div class="engine-title">直列四缸发动机 · 点火顺序 1-3-4-2</div>

    <!-- 操作提示 -->
    <div class="view-hint">🖱 拖拽旋转 &nbsp;·&nbsp; 滚轮缩放 &nbsp;·&nbsp; 悬停零件查看质检点</div>

    <!-- 视角控制 -->
    <div class="view-controls">
      <el-button size="small" round @click="toggleAutoRotate">
        {{ autoRotating ? '⏸ 暂停旋转' : '▶ 自动旋转' }}
      </el-button>
      <el-button size="small" round @click="resetView">⟳ 重置视角</el-button>
    </div>

    <!-- 底部控制面板 -->
    <div class="engine-panel">
      <el-button size="small" round type="primary" @click="running = !running">
        {{ running ? '⏸ 暂停运转' : '▶ 开始运转' }}
      </el-button>
      <div class="panel-slider">
        <span class="panel-label">转速</span>
        <el-slider v-model="rpm" :min="12" :max="240" :step="6" size="small" />
        <span class="panel-value">{{ rpm }} RPM</span>
      </div>
      <div class="panel-slider">
        <span class="panel-label">拆解</span>
        <el-slider v-model="explodeTarget" :min="0" :max="100" :step="1" size="small" />
        <span class="panel-value">{{ explodeTarget }}%</span>
      </div>
    </div>

    <!-- 悬停零件信息提示 -->
    <div v-show="hoverPart" class="part-tooltip" :style="tooltipStyle">
      <div class="tooltip-name">{{ hoverPart?.name }}</div>
      <div class="tooltip-qc">质检点：{{ hoverPart?.qc }}</div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { CSS2DRenderer, CSS2DObject } from 'three/examples/jsm/renderers/CSS2DRenderer.js'
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js'
import { buildEngine, ENGINE_CAMERA } from './engine/engineModel.js'

const props = defineProps({
  autoRotate: { type: Boolean, default: true },
  rotateSpeed: { type: Number, default: 0.3 },
  // 标签页是否激活：false 时暂停渲染，true 时恢复
  active: { type: Boolean, default: true }
})

const engineContainer = ref(null)

// ==================== 运行状态 ====================
const running = ref(true)
const rpm = ref(60)
const explodeTarget = ref(0)
const autoRotating = ref(props.autoRotate)
const hoverPart = ref(null)
const tipX = ref(0)
const tipY = ref(0)
const tooltipStyle = computed(() => ({ left: `${tipX.value + 16}px`, top: `${tipY.value + 12}px` }))

// ==================== Three.js 变量 ====================
let scene, camera, renderer, labelRenderer, controls, clock, animationId
let engine = null
let pmremGenerator = null
let theta = 0              // 曲轴累计转角
let explodeFactor = 0      // 拆解系数（平滑趋近 explodeTarget）
let savedCameraPosition = null
let savedTarget = null

// 悬停高亮
const raycaster = new THREE.Raycaster()
const pointer = new THREE.Vector2()
let hoverKey = null
let labelEls = []

// ==================== 场景初始化 ====================
const initScene = () => {
  const container = engineContainer.value
  const width = container.clientWidth
  const height = container.clientHeight

  // 容器不可见时（宽 0），下一帧重试
  if (width === 0 || height === 0) {
    requestAnimationFrame(initScene)
    return
  }

  scene = new THREE.Scene()
  scene.background = new THREE.Color(0x0a122e)

  camera = new THREE.PerspectiveCamera(50, width / height, 0.1, 100)
  camera.position.set(...ENGINE_CAMERA.position)

  renderer = new THREE.WebGLRenderer({ antialias: true })
  renderer.setSize(width, height)
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = THREE.PCFSoftShadowMap
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  renderer.toneMappingExposure = 1.05
  container.appendChild(renderer.domElement)

  // CSS2D 标签渲染层（覆盖在 canvas 上方，不拦截鼠标事件）
  labelRenderer = new CSS2DRenderer()
  labelRenderer.setSize(width, height)
  labelRenderer.domElement.style.position = 'absolute'
  labelRenderer.domElement.style.top = '0'
  labelRenderer.domElement.style.left = '0'
  labelRenderer.domElement.style.pointerEvents = 'none'
  container.appendChild(labelRenderer.domElement)

  // 环境反射（金属质感的关键）+ 灯光
  pmremGenerator = new THREE.PMREMGenerator(renderer)
  scene.environment = pmremGenerator.fromScene(new RoomEnvironment(), 0.04).texture
  scene.environmentIntensity = 0.55

  const dirLight = new THREE.DirectionalLight(0xffffff, 2.4)
  dirLight.position.set(6, 9, 4)
  dirLight.castShadow = true
  dirLight.shadow.mapSize.set(2048, 2048)
  dirLight.shadow.camera.left = -7
  dirLight.shadow.camera.right = 7
  dirLight.shadow.camera.top = 7
  dirLight.shadow.camera.bottom = -7
  dirLight.shadow.camera.far = 30
  dirLight.shadow.bias = -0.0004
  scene.add(dirLight)
  scene.add(new THREE.AmbientLight(0x334466, 0.5))

  // 接收阴影的地面 + 极坐标网格（科技感底衬）
  const ground = new THREE.Mesh(
      new THREE.CircleGeometry(7.5, 48),
      new THREE.ShadowMaterial({ opacity: 0.35 })
  )
  ground.rotation.x = -Math.PI / 2
  ground.position.y = -1.22
  ground.receiveShadow = true
  scene.add(ground)

  const grid = new THREE.PolarGridHelper(6.5, 16, 8, 64, 0x1d3a6e, 0x14284a)
  grid.position.y = -1.21
  scene.add(grid)

  // 发动机模型 + 零件标注
  engine = buildEngine()
  scene.add(engine.root)
  engine.labels.forEach((l) => {
    const div = document.createElement('div')
    div.textContent = l.text
    Object.assign(div.style, {
      padding: '2px 10px',
      background: 'rgba(10, 18, 46, 0.82)',
      border: '1px solid rgba(74, 158, 255, 0.45)',
      color: '#cfe4ff',
      fontSize: '11px',
      borderRadius: '4px',
      whiteSpace: 'nowrap',
      opacity: '0',
      transition: 'opacity 0.25s',
      pointerEvents: 'none'
    })
    l.anchor.add(new CSS2DObject(div))
    labelEls.push(div)
  })

  // 控制器
  controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.dampingFactor = 0.08
  controls.target.set(...ENGINE_CAMERA.target)
  controls.minDistance = 4
  controls.maxDistance = 18
  controls.maxPolarAngle = Math.PI * 0.52
  controls.autoRotate = autoRotating.value
  controls.autoRotateSpeed = props.rotateSpeed * 6
  controls.update()

  savedCameraPosition = camera.position.clone()
  savedTarget = controls.target.clone()

  clock = new THREE.Clock()
}

// ==================== 动画循环 ====================
const animate = () => {
  animationId = requestAnimationFrame(animate)

  const dt = Math.min(clock.getDelta(), 0.05)
  if (running.value) {
    theta += (rpm.value / 60) * Math.PI * 2 * dt
  }
  // 拆解系数平滑趋近目标值
  explodeFactor += (explodeTarget.value / 100 - explodeFactor) * Math.min(1, dt * 5)

  engine.update(theta, explodeFactor)

  // 标注透明度随拆解程度淡入
  const labelOpacity = String(THREE.MathUtils.clamp((explodeFactor - 0.15) / 0.25, 0, 1))
  labelEls.forEach((el) => { el.style.opacity = labelOpacity })

  // 拆解后整机抬升，视角目标跟随上移保持构图居中
  controls.target.y = ENGINE_CAMERA.target[1] + 1.3 * explodeFactor
  controls.update()

  renderer.render(scene, camera)
  labelRenderer.render(scene, camera)
}

// ==================== 悬停高亮 ====================
const partByKey = () => Object.fromEntries(engine.parts.map((p) => [p.key, p]))

const onPointerMove = (e) => {
  if (!renderer || !engine) return
  const rect = engineContainer.value.getBoundingClientRect()
  pointer.x = ((e.clientX - rect.left) / rect.width) * 2 - 1
  pointer.y = -((e.clientY - rect.top) / rect.height) * 2 + 1

  raycaster.setFromCamera(pointer, camera)
  const hits = raycaster.intersectObjects(engine.pickMeshes, false)
  const key = hits.length ? hits[0].object.userData.partKey : null

  if (key !== hoverKey) {
    clearHighlight()
    if (key) highlight(key)
    hoverKey = key
  }

  if (key) {
    hoverPart.value = partByKey()[key]
    tipX.value = e.clientX - rect.left
    tipY.value = e.clientY - rect.top
  } else {
    hoverPart.value = null
  }
}

const onPointerLeave = () => {
  clearHighlight()
  hoverKey = null
  hoverPart.value = null
}

function highlight(key) {
  const part = partByKey()[key]
  const seen = new Set()
  part.meshes.forEach((m) => {
    if (seen.has(m.material)) return
    seen.add(m.material)
    m.material.emissive.setHex(0x2f7df6)
    m.material.emissiveIntensity = 0.55
  })
}

function clearHighlight() {
  if (!engine) return
  const seen = new Set()
  engine.parts.forEach((p) => p.meshes.forEach((m) => {
    if (seen.has(m.material)) return
    seen.add(m.material)
    m.material.emissive.setHex(m.material.userData.baseEmissive ?? 0)
    m.material.emissiveIntensity = m.material.userData.baseEmissiveIntensity ?? 1
  }))
}

// ==================== 视角控制 ====================
const toggleAutoRotate = () => {
  autoRotating.value = !autoRotating.value
  if (controls) controls.autoRotate = autoRotating.value
}

const resetView = () => {
  if (camera && controls && savedCameraPosition) {
    camera.position.copy(savedCameraPosition)
    controls.target.copy(savedTarget)
    controls.update()
  }
}

// ==================== 暂停 / 恢复（标签页切换时释放 GPU） ====================
const pause = () => {
  if (animationId) {
    cancelAnimationFrame(animationId)
    animationId = null
  }
}

const resume = () => {
  if (!renderer) {
    initScene()
  }
  if (!animationId) {
    clock.getDelta()   // 丢弃暂停期间的累积时间
    animate()
  }
}

watch(() => props.active, (val) => { val ? resume() : pause() })

// ==================== 窗口大小变化 ====================
const handleResize = () => {
  if (!renderer) return
  const container = engineContainer.value
  const width = container.clientWidth
  const height = container.clientHeight
  camera.aspect = width / height
  camera.updateProjectionMatrix()
  renderer.setSize(width, height)
  labelRenderer.setSize(width, height)
}

// ==================== 生命周期 ====================
onMounted(() => {
  if (props.active) {
    initScene()
    animate()
    window.addEventListener('resize', handleResize)
  }
})

onBeforeUnmount(() => {
  if (animationId) cancelAnimationFrame(animationId)
  window.removeEventListener('resize', handleResize)
  if (engine) engine.dispose()
  if (pmremGenerator) pmremGenerator.dispose()
  if (labelRenderer) {
    labelRenderer.domElement.remove()
  }
  if (renderer) {
    renderer.dispose()
    renderer.domElement.remove()
  }
})
</script>

<style scoped>
.engine-wrapper {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 400px;
}
.engine-container {
  position: relative;
  width: 100%;
  height: 100%;
  cursor: grab;
}
.engine-container:active {
  cursor: grabbing;
}
.engine-title {
  position: absolute;
  top: 12px;
  left: 14px;
  font-size: 13px;
  color: rgba(207, 228, 255, 0.85);
  background: rgba(10, 18, 46, 0.6);
  border: 1px solid rgba(74, 158, 255, 0.25);
  border-radius: 6px;
  padding: 4px 12px;
  pointer-events: none;
  user-select: none;
}
.view-hint {
  position: absolute;
  bottom: 76px;
  left: 50%;
  transform: translateX(-50%);
  font-size: 12px;
  color: rgba(255, 255, 255, 0.45);
  pointer-events: none;
  user-select: none;
}
.view-controls {
  position: absolute;
  top: 12px;
  right: 12px;
  display: flex;
  gap: 8px;
}
.engine-panel {
  position: absolute;
  bottom: 14px;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 18px;
  background: rgba(10, 18, 46, 0.78);
  backdrop-filter: blur(8px);
  border: 1px solid rgba(74, 158, 255, 0.25);
  border-radius: 10px;
  padding: 10px 18px;
}
.panel-slider {
  display: flex;
  align-items: center;
  gap: 10px;
}
.panel-label {
  font-size: 12px;
  color: #a8c6ee;
  white-space: nowrap;
}
.panel-value {
  font-size: 12px;
  color: #4a9eff;
  white-space: nowrap;
  min-width: 58px;
}
.engine-panel :deep(.el-slider) {
  width: 130px;
}
.part-tooltip {
  position: absolute;
  z-index: 10;
  pointer-events: none;
  background: rgba(10, 18, 46, 0.92);
  border: 1px solid rgba(74, 158, 255, 0.5);
  border-radius: 8px;
  padding: 8px 12px;
  max-width: 260px;
}
.tooltip-name {
  font-size: 13px;
  font-weight: 600;
  color: #4a9eff;
  margin-bottom: 4px;
}
.tooltip-qc {
  font-size: 12px;
  color: #cfe4ff;
  line-height: 1.5;
}
</style>
