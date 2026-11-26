<template>
  <div class="model-wrapper">
    <div ref="modelContainer" class="model-container" @pointermove="onPointerMove" @pointerleave="onPointerLeave"></div>

    <!-- 加载进度（预加载未完成时显示） -->
    <div v-show="progress < 100" class="load-overlay">
      <div class="load-ring"></div>
      <div class="load-text">整车模型加载中 {{ progress }}%</div>
      <el-progress :percentage="progress" :stroke-width="6" :show-text="false" class="load-bar" />
    </div>

    <!-- 标题角标 -->
    <div class="car-title">Aston Martin DB11 · 整车拆解视图</div>

    <!-- 操作提示 -->
    <div class="view-hint">🖱 拖拽旋转 &nbsp;·&nbsp; 滚轮缩放 &nbsp;·&nbsp; 悬停部件查看质检点</div>

    <!-- 视角控制 -->
    <div class="view-controls">
      <el-button size="small" round @click="toggleAutoRotate">
        {{ autoRotating ? '⏸ 暂停旋转' : '▶ 自动旋转' }}
      </el-button>
      <el-button size="small" round @click="resetView">⟳ 重置视角</el-button>
    </div>

    <!-- 底部控制面板 -->
    <div class="car-panel">
      <div class="panel-item">
        <span class="panel-label">车漆</span>
        <el-color-picker v-model="paintColor" size="small" :predefine="PAINT_PRESETS" />
      </div>
      <div class="panel-item panel-slider">
        <span class="panel-label">拆解</span>
        <el-slider v-model="explodeTarget" :min="0" :max="100" :step="1" size="small" />
        <span class="panel-value">{{ explodeTarget }}%</span>
      </div>
    </div>

    <!-- 悬停部件信息提示 -->
    <div v-show="hoverPart" class="part-tooltip" :style="tooltipStyle">
      <div class="tooltip-name">{{ hoverPart?.label }}</div>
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
import { preloadCarModel, collectCarParts } from './carModel.js'

const props = defineProps({
  autoRotate: { type: Boolean, default: true },
  rotateSpeed: { type: Number, default: 0.3 },
  // 标签页是否激活：false 时暂停渲染，true 时恢复
  active: { type: Boolean, default: true }
})

// 车漆预设色（呼应平台蓝 + 经典跑车色）
const PAINT_PRESETS = ['#2f7df6', '#0f4fc0', '#c0392b', '#e67e22', '#27ae60', '#8e44ad', '#e9e9e2']

const modelContainer = ref(null)

// ==================== 运行状态 ====================
const progress = ref(0)
const explodeTarget = ref(0)
const paintColor = ref('#2f7df6')
const autoRotating = ref(props.autoRotate)
const hoverPart = ref(null)
const tipX = ref(0)
const tipY = ref(0)
const tooltipStyle = computed(() => ({ left: `${tipX.value + 16}px`, top: `${tipY.value + 12}px` }))

// ==================== Three.js 变量 ====================
let scene, camera, renderer, labelRenderer, controls, clock, animationId
let model = null              // gltf.scene
let carParts = []             // 部件注册表（拆解/悬停/标注）
let paintMats = []            // 车漆材质引用
let pmremGenerator = null
let explodeFactor = 0
let savedCameraPosition = null
let savedTarget = null
let pickMeshes = []           // 射线拾取目标
let labelEls = []

const raycaster = new THREE.Raycaster()
const pointer = new THREE.Vector2()
let hoverKey = null

// ==================== 场景初始化 ====================
const initScene = () => {
  const container = modelContainer.value
  const width = container.clientWidth
  const height = container.clientHeight

  // 容器不可见时（宽 0），下一帧重试
  if (width === 0 || height === 0) {
    requestAnimationFrame(initScene)
    return
  }

  scene = new THREE.Scene()
  scene.background = new THREE.Color(0x0a122e)

  camera = new THREE.PerspectiveCamera(60, width / height, 0.1, 100)
  camera.position.set(0, 2, 6)

  renderer = new THREE.WebGLRenderer({ antialias: true })
  renderer.setSize(width, height)
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = THREE.PCFSoftShadowMap
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  renderer.toneMappingExposure = 1.1
  container.appendChild(renderer.domElement)

  // CSS2D 标签层
  labelRenderer = new CSS2DRenderer()
  labelRenderer.setSize(width, height)
  labelRenderer.domElement.style.position = 'absolute'
  labelRenderer.domElement.style.top = '0'
  labelRenderer.domElement.style.left = '0'
  labelRenderer.domElement.style.pointerEvents = 'none'
  container.appendChild(labelRenderer.domElement)

  // 环境反射（车漆金属质感的关键）+ 灯光
  pmremGenerator = new THREE.PMREMGenerator(renderer)
  scene.environment = pmremGenerator.fromScene(new RoomEnvironment(), 0.04).texture
  scene.environmentIntensity = 0.7

  const keyLight = new THREE.DirectionalLight(0xffffff, 2.2)
  keyLight.position.set(6, 8, 5)
  keyLight.castShadow = true
  keyLight.shadow.mapSize.set(2048, 2048)
  keyLight.shadow.camera.left = -5
  keyLight.shadow.camera.right = 5
  keyLight.shadow.camera.top = 5
  keyLight.shadow.camera.bottom = -5
  keyLight.shadow.bias = -0.0004
  scene.add(keyLight)

  const rimLight = new THREE.DirectionalLight(0x4a9eff, 1.2)   // 冷蓝轮廓光
  rimLight.position.set(-7, 4, -6)
  scene.add(rimLight)

  const warmLight = new THREE.DirectionalLight(0xffb37a, 0.5)  // 暖橙补光
  warmLight.position.set(5, 2, -7)
  scene.add(warmLight)

  scene.add(new THREE.AmbientLight(0x334466, 0.45))

  // 阴影地面 + 极坐标网格
  const ground = new THREE.Mesh(
    new THREE.CircleGeometry(6.5, 48),
    new THREE.ShadowMaterial({ opacity: 0.4 })
  )
  ground.rotation.x = -Math.PI / 2
  ground.position.y = -0.45
  ground.receiveShadow = true
  scene.add(ground)

  const grid = new THREE.PolarGridHelper(5.5, 16, 8, 64, 0x1d3a6e, 0x14284a)
  grid.position.y = -0.44
  scene.add(grid)

  controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.dampingFactor = 0.08
  controls.minDistance = 2
  controls.maxDistance = 16
  controls.maxPolarAngle = Math.PI * 0.52
  controls.autoRotate = autoRotating.value
  controls.autoRotateSpeed = props.rotateSpeed * 6

  clock = new THREE.Clock()

  // 模型此时已在后台预加载（页面打开时就开始了），通常瞬间就绪
  loadModel()
}

// ==================== 模型装配（吃预加载缓存的 Promise） ====================
const loadModel = async () => {
  try {
    const gltf = await preloadCarModel((pct) => { progress.value = pct })
    progress.value = 100
    if (!renderer) return   // 组件已卸载

    model = gltf.scene

    // ===== 自动适配：统一缩放到目标展示尺寸并落地居中 =====
    const rawBox = new THREE.Box3().setFromObject(model)
    const rawSize = rawBox.getSize(new THREE.Vector3())
    const rawMaxDim = Math.max(rawSize.x, rawSize.y, rawSize.z)
    const targetSize = 3.2
    const scale = targetSize / rawMaxDim
    model.scale.set(scale, scale, scale)

    const box = new THREE.Box3().setFromObject(model)
    const size = box.getSize(new THREE.Vector3())
    const center = box.getCenter(new THREE.Vector3())
    model.position.sub(center)
    model.position.y += size.y / 2 - 0.42      // 底部贴近阴影地面

    // 相机适配
    const maxDim = Math.max(size.x, size.y, size.z)
    const fov = camera.fov * (Math.PI / 180)
    const distance = maxDim / (2 * Math.tan(fov / 2)) * 1.35
    camera.position.set(distance * 0.55, distance * 0.5, distance)
    controls.target.set(0, size.y * 0.25, 0)
    controls.update()
    savedCameraPosition = camera.position.clone()
    savedTarget = controls.target.clone()

    scene.add(model)

    // ===== 部件注册：拆解 / 悬停 / 标注 =====
    const carCenter = new THREE.Box3().setFromObject(model).getCenter(new THREE.Vector3())
    carParts = collectCarParts(model, carCenter)
    pickMeshes = carParts.flatMap((p) => p.meshes)

    // 悬停高亮的材质基线记录
    const seenMats = new Set()
    carParts.forEach((p) => p.meshes.forEach((m) => {
      if (!seenMats.has(m.material)) {
        seenMats.add(m.material)
        m.material.userData.baseEmissive = m.material.emissive.getHex()
        m.material.userData.baseEmissiveIntensity = m.material.emissiveIntensity
      }
    }))

    // ===== 车漆上色 =====
    paintMats = collectPaintMaterials(model)
    applyPaint()

    // ===== 部件标注（CSS2D，锚点挂在部件节点下，拆解时跟随移动） =====
    carParts.forEach((p) => {
      const div = document.createElement('div')
      div.textContent = p.label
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
      const anchor = new THREE.Object3D()
      anchor.position.copy(p.centerLocal)
      anchor.position.y += 0.18
      p.node.add(anchor)
      anchor.add(new CSS2DObject(div))
      labelEls.push(div)
    })

    // 预编译着色器，避免第一帧掉帧
    await renderer.compileAsync(scene, camera)
  } catch (err) {
    console.error('整车模型装配失败:', err)
  }
}

// 收集车漆材质（CarPaint 前缀）
function collectPaintMaterials(root) {
  const mats = new Set()
  root.traverse((o) => {
    if (o.isMesh && o.material && typeof o.material.name === 'string' && o.material.name.startsWith('CarPaint')) {
      mats.add(o.material)
    }
  })
  return [...mats]
}

function applyPaint() {
  if (!paintMats.length) return
  paintMats.forEach((m) => m.color.set(paintColor.value))
}

// ==================== 动画循环 ====================
const animate = () => {
  animationId = requestAnimationFrame(animate)

  const dt = Math.min(clock.getDelta(), 0.05)
  explodeFactor += (explodeTarget.value / 100 - explodeFactor) * Math.min(1, dt * 5)

  // 拆解：各部件沿预计算方向偏移（父级变换静态，局部方向缓存可复用）
  if (carParts.length) {
    for (const p of carParts) {
      p.node.position.copy(p.origPos).addScaledVector(p.dirLocal, explodeFactor * p.strength)
    }
    const labelOpacity = String(THREE.MathUtils.clamp((explodeFactor - 0.12) / 0.22, 0, 1))
    labelEls.forEach((el) => { el.style.opacity = labelOpacity })
  }

  controls.update()
  renderer.render(scene, camera)
  labelRenderer.render(scene, camera)
}

// ==================== 悬停高亮 ====================
const partByLabel = () => Object.fromEntries(carParts.map((p) => [p.label, p]))

function findPartKey(object) {
  let cur = object
  while (cur) {
    if (cur.userData?.partKey) return cur.userData.partKey
    cur = cur.parent
  }
  return null
}

const onPointerMove = (e) => {
  if (!renderer || !carParts.length) return
  const rect = modelContainer.value.getBoundingClientRect()
  pointer.x = ((e.clientX - rect.left) / rect.width) * 2 - 1
  pointer.y = -((e.clientY - rect.top) / rect.height) * 2 + 1

  raycaster.setFromCamera(pointer, camera)
  const hits = raycaster.intersectObjects(pickMeshes, false)
  const key = hits.length ? findPartKey(hits[0].object) : null

  if (key !== hoverKey) {
    clearHighlight()
    if (key) highlight(key)
    hoverKey = key
  }

  if (key) {
    hoverPart.value = partByLabel()[key]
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

function highlight(label) {
  const part = partByLabel()[label]
  const seen = new Set()
  part.meshes.forEach((m) => {
    if (seen.has(m.material)) return
    seen.add(m.material)
    m.material.emissive.setHex(0x2f7df6)
    m.material.emissiveIntensity = 0.45
  })
}

function clearHighlight() {
  if (!carParts.length) return
  const seen = new Set()
  carParts.forEach((p) => p.meshes.forEach((m) => {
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

// ==================== 暂停 / 恢复 ====================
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
    clock.getDelta()
    animate()
  }
}

watch(() => props.active, (val) => { val ? resume() : pause() })

// 车漆换色（模型就绪后实时生效）
watch(paintColor, () => applyPaint())

// ==================== 窗口大小变化 ====================
const handleResize = () => {
  if (!renderer) return
  const container = modelContainer.value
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
  // 注意：模型几何体/纹理是模块级缓存（预加载单例），这里不 dispose，
  // 只释放渲染器与本次会话的资源
  if (pmremGenerator) pmremGenerator.dispose()
  if (labelRenderer) labelRenderer.domElement.remove()
  if (renderer) {
    renderer.dispose()
    renderer.domElement.remove()
  }
})
</script>

<style scoped>
.model-wrapper {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 400px;
}
.model-container {
  position: relative;
  width: 100%;
  height: 100%;
  cursor: grab;
}
.model-container:active {
  cursor: grabbing;
}
.load-overlay {
  position: absolute;
  inset: 0;
  z-index: 20;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  background: rgba(10, 18, 46, 0.85);
}
.load-ring {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  border: 3px solid rgba(74, 158, 255, 0.2);
  border-top-color: #4a9eff;
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to { transform: rotate(360deg); }
}
.load-text {
  font-size: 13px;
  color: #a8c6ee;
}
.load-bar {
  width: 200px;
}
.car-title {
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
  bottom: 64px;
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
.car-panel {
  position: absolute;
  bottom: 14px;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 22px;
  background: rgba(10, 18, 46, 0.78);
  backdrop-filter: blur(8px);
  border: 1px solid rgba(74, 158, 255, 0.25);
  border-radius: 10px;
  padding: 10px 18px;
}
.panel-item {
  display: flex;
  align-items: center;
  gap: 10px;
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
  min-width: 36px;
}
.car-panel :deep(.el-slider) {
  width: 140px;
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
