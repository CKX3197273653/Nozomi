import * as THREE from 'three'
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js'
import defaultModelUrl from './Aston_Martin.glb'

/**
 * 整车模型加载模块
 *
 * 性能关键点：模块被 import 的瞬间（Visual3D 页面打开时）就开始后台预加载 GLB，
 * 解析完成后缓存 Promise。用户切到「3D模型」标签页时模型已就绪，无主线程卡顿。
 */

const loader = new GLTFLoader()

let gltfPromise = null
let latestProgress = 0
const progressSubscribers = new Set()

function notifyProgress(p) {
  latestProgress = p
  progressSubscribers.forEach((fn) => fn(p))
}

/**
 * 预加载整车模型（幂等，多次调用共享同一 Promise）
 * @param {(pct:number)=>void} [onProgress] 订阅加载进度（0~100）
 * @returns {Promise<object>} gltf 对象（含 scene / materials）
 */
export function preloadCarModel(onProgress) {
  if (!gltfPromise) {
    gltfPromise = new Promise((resolve, reject) => {
      loader.load(
        defaultModelUrl,
        (gltf) => {
          notifyProgress(100)
          resolve(gltf)
        },
        (e) => {
          if (e.total > 0) {
            notifyProgress(Math.round((e.loaded / e.total) * 100))
          }
        },
        reject
      )
    })
  }
  if (onProgress) {
    progressSubscribers.add(onProgress)
    onProgress(latestProgress)
  }
  return gltfPromise
}

// 模块加载即开始预加载（页面打开、引擎标签页展示期间后台完成解析）
preloadCarModel()

/**
 * 车辆部件注册表：按节点名模式匹配 → 中文名 / 质检点 / 拆解强度 / 拆解方向特例
 * 注意：GLTFLoader 会用 PropertyBinding.sanitizeNodeName 清洗节点名，
 * 原始名里的 `:` `.` `/` 会被删除、空格替换为 `_`（如 VOL:M_CarPaint_Max → VOLM_CarPaint_Max），
 * 因此这里的模式不使用这些字符。
 * 拆解方向：'out' 径向远离车心，'up' 强制上移，'down' 下移，'x-'/'x+' 沿 X 外移
 */
export const CAR_PART_PATTERNS = [
  { test: /CarPaint_Max$/, label: '车身外壳', qc: '漆面色差 ΔE≤1.5、膜厚均匀性、车身缝隙度', dir: 'up', strength: 1.35 },
  { test: /3DWheel[ _]Front[ _]L/, label: '车轮 左前', qc: '轮毂动平衡 ≤5g、径向跳动、胎压', dir: 'x-', strength: 1.6 },
  { test: /3DWheel[ _]Front[ _]R/, label: '车轮 右前', qc: '轮毂动平衡 ≤5g、径向跳动、胎压', dir: 'x+', strength: 1.6 },
  { test: /3DWheel[ _]Rear[ _]L/, label: '车轮 左后', qc: '轮毂动平衡 ≤5g、径向跳动、胎压', dir: 'x-', strength: 1.6 },
  { test: /3DWheel[ _]Rear[ _]R/, label: '车轮 右后', qc: '轮毂动平衡 ≤5g、径向跳动、胎压', dir: 'x+', strength: 1.6 },
  { test: /Calliper[ _](Front|Rear)[ _][LR]/, label: '制动卡钳', qc: '活塞密封性、制动液渗漏、卡钳支架扭矩', dir: 'out', strength: 1.7 },
  { test: /Engine_Max$/, label: '发动机总成', qc: '缸压测试、油液渗漏、机脚胶扭矩', dir: 'down', strength: 1.1 },
  { test: /Chassis_Max/, label: '底盘车架', qc: '衬套紧固扭矩、防锈涂层、四轮定位参数', dir: 'down', strength: 0.7 },
  { test: /Interior_SetRT_Max/, label: '内饰总成', qc: '装配间隙、异响、气囊标识', dir: 'up', strength: 0.55 },
  { test: /LightGlass_Clear_Max/, label: '灯光玻璃罩', qc: '透光率、雾灯防水等级、配光性能', dir: 'out', strength: 1.3 },
  { test: /Light_Max$/, label: '大灯总成', qc: '灯光亮度/色温、照射角度、密封性', dir: 'out', strength: 1.5 },
  { test: /GrilleA_Max|GrilleC_Max/, label: '进气格栅', qc: '格栅间隙、风阻系数影响、卡扣强度', dir: 'out', strength: 1.4 },
  { test: /GlassOpaque_Mirror_Max/, label: '外后视镜', qc: '镜面曲率、折叠机构耐久、加热除雾', dir: 'out', strength: 1.6 },
  { test: /Badge_Max/, label: '徽标', qc: '贴合牢度、logo 定位精度', dir: 'out', strength: 1.7 },
  { test: /LicensePlate_Max/, label: '牌照板', qc: '牌照安装孔位、反光性能', dir: 'out', strength: 1.8 },
  { test: /AluminumBlackRough_Max|ChromeSmooth_Max/, label: '外饰金属件', qc: '镀层附着力、氧化斑、装配面平整度', dir: 'out', strength: 1.25 },
  { test: /Glass_WindowFront_Max|WindowSurroundFront_Max/, label: '车窗玻璃', qc: '透光率、密封条贴合、升降顺畅度', dir: 'up', strength: 0.9 }
]

/**
 * 从模型场景中收集部件注册表
 * @param {THREE.Object3D} root gltf.scene
 * @param {THREE.Vector3} carCenter 整车包围盒中心（世界坐标）
 * @returns {Array<{node, key, label, qc, dirLocal, strength, origPos, meshes, centerLocal}>}
 */
export function collectCarParts(root, carCenter) {
  const parts = []
  const found = new Set()

  root.traverse((node) => {
    if (!node.name) return
    const def = CAR_PART_PATTERNS.find((p) => p.test.test(node.name))
    if (!def || found.has(def.label)) return

    // 每个模式只取第一个匹配的"最上层"节点（避免子节点重复注册）
    let isTopMatch = true
    for (const p of parts) {
      if (isDescendant(node, p.node)) { isTopMatch = false; break }
    }
    if (!isTopMatch) return

    found.add(def.label)
    node.userData.partKey = def.label
    parts.push({ node, def, origPos: node.position.clone() })
  })

  // 计算世界空间拆解方向 → 预转换到各部件的父级局部空间（父级变换静态，只需算一次）
  const q = new THREE.Quaternion()
  const s = new THREE.Vector3()
  const dirWorld = new THREE.Vector3()
  const tmpBox = new THREE.Box3()
  const tmpCenter = new THREE.Vector3()

  for (const p of parts) {
    tmpBox.setFromObject(p.node)
    tmpBox.getCenter(tmpCenter)

    // 径向方向（世界空间）：部件中心 - 整车中心
    dirWorld.copy(tmpCenter).sub(carCenter)
    dirWorld.y = 0                                  // 径向只取水平分量，垂直由特例控制
    if (dirWorld.lengthSq() < 1e-6) dirWorld.set(0, 0, 1)
    dirWorld.normalize()

    if (p.def.dir === 'up') dirWorld.set(0, 1, 0).normalize()
    else if (p.def.dir === 'down') dirWorld.set(0, -1, 0).normalize()
    else if (p.def.dir === 'x-') dirWorld.set(-1, 0.12, 0).normalize()
    else if (p.def.dir === 'x+') dirWorld.set(1, 0.12, 0).normalize()

    // 世界方向 → 父级局部空间方向（除以父级世界缩放）
    p.node.parent.getWorldQuaternion(q).invert()
    p.node.parent.getWorldScale(s)
    const dirLocal = dirWorld.clone().applyQuaternion(q).divide(s)

    // 标注锚点：部件包围盒中心转换到部件局部坐标
    p.node.updateWorldMatrix(true, false)
    const centerLocal = p.node.worldToLocal(tmpCenter.clone())

    p.dirLocal = dirLocal
    p.centerLocal = centerLocal
    p.key = p.def.label
    p.label = p.def.label
    p.qc = p.def.qc
    p.strength = p.def.strength
    p.meshes = []
    p.node.traverse((o) => { if (o.isMesh) p.meshes.push(o) })
  }
  return parts
}

function isDescendant(node, ancestor) {
  let cur = node.parent
  while (cur) {
    if (cur === ancestor) return true
    cur = cur.parent
  }
  return false
}
