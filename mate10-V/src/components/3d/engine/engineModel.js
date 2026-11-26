import * as THREE from 'three'

/**
 * 程序化直列四缸发动机模型（纯 Three.js 构建，无外部资源）
 *
 * 坐标系约定：
 *   X 轴 —— 发动机长度方向（四缸排列方向）
 *   Y 轴 —— 向上（活塞行程方向）
 *   Z 轴 —— 曲柄摆动平面
 * 曲轴中心位于原点，曲轴组绕 X 轴旋转。
 *
 * 运动学（曲柄连杆机构）：
 *   曲柄销位置  y = r·cos(θ+φ)，z = r·sin(θ+φ)
 *   活塞销高度  y = r·cos(θ+φ) + √(l² − r²·sin²(θ+φ))
 *   相位 φ = [0, π, π, 0]：平面曲轴，1、4 缸同相，2、3 缸反相
 *   点火顺序 1-3-4-2（四冲程，每缸 720° 一个循环）
 */

// ---------- 关键尺寸 ----------
const CYL_COUNT = 4
const CYL_SPACING = 1.5          // 缸心距
const CRANK_R = 0.45             // 曲柄半径（行程的一半）
const ROD_L = 1.85               // 连杆长度（大头孔到小头孔中心距）
const PISTON_R = 0.5             // 活塞半径
const SLEEVE_R = 0.56            // 缸套外半径（略大于活塞）
const SLEEVE_BOTTOM = 1.1        // 缸套下沿（保证活塞裙部在下止点不脱出）
const SLEEVE_TOP = 2.78          // 缸套上沿（活塞顶在上止点上方留 0.07 余量）
const HEAD_BOTTOM = 2.8          // 气缸盖底面
const PHASES = [0, Math.PI, Math.PI, 0]
// 点火顺序 1-3-4-2 → 缸号（0 基）依次点火，每缸间隔 180° 曲轴转角
const FIRE_ORDER = [0, 2, 3, 1]

// ---------- 拆解视图偏移量 ----------
const EXPLODE = {
  head: 2.2,        // 气缸盖上移
  piston: 1.9,      // 活塞上移
  block: 0.75,      // 缸体上移
  crank: -1.25,     // 曲轴下移
  flywheel: 1.8,    // 飞轮沿 X 外移
  lift: 1.3         // 整体抬升（保证拆解后不穿地）
}

// 材质工厂：每个零件组独立 clone，支持悬停时单独高亮
const matAlu = () => new THREE.MeshStandardMaterial({ color: 0xcfd6de, metalness: 0.85, roughness: 0.4 })
const matSteel = () => new THREE.MeshStandardMaterial({ color: 0x97a1ac, metalness: 0.95, roughness: 0.28 })
const matDarkSteel = () => new THREE.MeshStandardMaterial({ color: 0x565e68, metalness: 0.9, roughness: 0.35 })
const matAccent = () => new THREE.MeshStandardMaterial({ color: 0x2f7df6, metalness: 0.45, roughness: 0.5 })
const matCeramic = () => new THREE.MeshStandardMaterial({ color: 0xe9e9e2, metalness: 0.05, roughness: 0.35 })
const matGlass = () => new THREE.MeshStandardMaterial({
  color: 0x8fbaff, metalness: 0.1, roughness: 0.08,
  transparent: true, opacity: 0.16, side: THREE.DoubleSide, depthWrite: false
})

/** 缸心 X 坐标：-2.25 / -0.75 / 0.75 / 2.25 */
const cylX = (i) => (i - (CYL_COUNT - 1) / 2) * CYL_SPACING

/** 绕 X 轴的圆柱段（曲轴主轴颈/连杆轴颈等） */
function shaftAlongX(radius, length, material, x, y, z) {
  const geo = new THREE.CylinderGeometry(radius, radius, length, 24)
  const mesh = new THREE.Mesh(geo, material)
  mesh.rotation.z = Math.PI / 2
  mesh.position.set(x, y, z)
  return mesh
}

/**
 * 构建发动机模型
 * @returns {{ root, parts, pickMeshes, labels, update, dispose }}
 */
export function buildEngine() {
  const root = new THREE.Group()
  const parts = []       // 零件注册表（悬停高亮 / 质检信息）
  const pickMeshes = []  // 射线拾取目标（火焰等特效网格不参与）

  // 注册零件：遍历 group 内所有 mesh 打上 partKey 标记
  function registerPart({ key, name, qc, group }) {
    const part = { key, name, qc, group, meshes: [] }
    group.traverse((o) => {
      if (o.isMesh) {
        o.userData.partKey = key
        o.castShadow = !o.material.transparent
        o.receiveShadow = !o.material.transparent
        pickMeshes.push(o)
      }
    })
    parts.push(part)
    return part
  }

  // ==================== 气缸体（半透明缸套 + 曲轴箱 + 底座） ====================
  const blockGroup = new THREE.Group()
  const glass = matGlass()

  // 曲轴箱：半透明"玻璃"壳体，内部曲轴连杆可见
  const crankcase = new THREE.Mesh(new THREE.BoxGeometry(5.9, 1.9, 1.7), glass)
  crankcase.position.y = -0.05
  blockGroup.add(crankcase)

  // 四个缸套（开口圆筒，能看见内部活塞）+ 缸口装饰环
  const sleeveGeo = new THREE.CylinderGeometry(SLEEVE_R, SLEEVE_R, SLEEVE_TOP - SLEEVE_BOTTOM, 32, 1, true)
  const rimGeo = new THREE.TorusGeometry(SLEEVE_R, 0.03, 12, 40)
  for (let i = 0; i < CYL_COUNT; i++) {
    const sleeve = new THREE.Mesh(sleeveGeo, glass)
    sleeve.position.set(cylX(i), (SLEEVE_TOP + SLEEVE_BOTTOM) / 2, 0)
    blockGroup.add(sleeve)
    const rim = new THREE.Mesh(rimGeo, matAccent())
    rim.rotation.x = Math.PI / 2
    rim.position.set(cylX(i), SLEEVE_TOP - 0.02, 0)
    blockGroup.add(rim)
  }

  // 缸垫（蓝色薄层，缸体与缸盖分界）
  const gasket = new THREE.Mesh(new THREE.BoxGeometry(5.9, 0.04, 1.62), matAccent())
  gasket.position.y = SLEEVE_TOP + 0.02
  blockGroup.add(gasket)

  // 底座
  const base = new THREE.Mesh(new THREE.BoxGeometry(6.6, 0.16, 2.2), matDarkSteel())
  base.position.y = -1.1
  blockGroup.add(base)

  root.add(blockGroup)
  registerPart({
    key: 'block', name: '气缸体', group: blockGroup,
    qc: '铸件 X 光探伤、缸孔圆柱度 ≤0.02mm、水道密封性'
  })

  // ==================== 气缸盖（含火花塞） ====================
  const headGroup = new THREE.Group()
  const headMat = matAlu()
  const headBox = new THREE.Mesh(new THREE.BoxGeometry(5.9, 0.75, 1.6), headMat)
  headBox.position.y = HEAD_BOTTOM + 0.375
  headGroup.add(headBox)

  // 气门室盖（品牌蓝点缀）
  const cover = new THREE.Mesh(new THREE.BoxGeometry(5.4, 0.22, 1.2), matAccent())
  cover.position.y = HEAD_BOTTOM + 0.75 + 0.11
  headGroup.add(cover)

  // 进气道凸台（-Z 侧）
  const runnerGeo = new THREE.BoxGeometry(0.52, 0.26, 0.34)
  for (let i = 0; i < CYL_COUNT; i++) {
    const runner = new THREE.Mesh(runnerGeo, matDarkSteel())
    runner.position.set(cylX(i), HEAD_BOTTOM + 0.42, -0.82)
    headGroup.add(runner)
  }

  // 火花塞 ×4（六方壳体 + 白瓷 + 端子），壳体材质独立便于点火发光
  const plugHexMats = []
  const hexGeo = new THREE.CylinderGeometry(0.09, 0.09, 0.16, 6)
  const ceramicGeo = new THREE.CylinderGeometry(0.055, 0.055, 0.18, 16)
  const termGeo = new THREE.SphereGeometry(0.045, 12, 10)
  for (let i = 0; i < CYL_COUNT; i++) {
    const hexMat = matDarkSteel()
    hexMat.emissive = new THREE.Color(0xff8a3d)
    hexMat.emissiveIntensity = 0
    plugHexMats.push(hexMat)

    const hex = new THREE.Mesh(hexGeo, hexMat)
    hex.position.set(cylX(i), HEAD_BOTTOM + 0.86 + 0.08, 0)
    const ceramic = new THREE.Mesh(ceramicGeo, matCeramic())
    ceramic.position.set(cylX(i), HEAD_BOTTOM + 0.86 + 0.25, 0)
    const terminal = new THREE.Mesh(termGeo, matSteel())
    terminal.position.set(cylX(i), HEAD_BOTTOM + 0.86 + 0.37, 0)
    headGroup.add(hex, ceramic, terminal)
  }

  root.add(headGroup)
  registerPart({
    key: 'head', name: '气缸盖', group: headGroup,
    qc: '结合面平面度 ≤0.05mm、气门座密封性、火花塞孔螺纹'
  })

  // ==================== 曲轴（主轴颈 + 曲柄臂 + 连杆轴颈 + 平衡重 + 飞轮） ====================
  // crankWrap：静态外壳（负责拆解下沉）；crank：旋转组
  const crankWrap = new THREE.Group()
  const crank = new THREE.Group()
  crankWrap.add(crank)

  // 五道主轴颈
  const journalMat = matSteel()
  for (const x of [-3.05, -1.5, 0, 1.5, 3.05]) {
    crank.add(shaftAlongX(0.17, 0.46, journalMat, x, 0, 0))
  }

  // 每缸：两片曲柄臂 + 对侧平衡重 + 一根连杆轴颈
  const webGeo = new THREE.BoxGeometry(0.14, 1.55, 0.62)
  const cwGeo = new THREE.BoxGeometry(0.14, 0.6, 1.05)
  const webMat = matSteel()
  for (let i = 0; i < CYL_COUNT; i++) {
    const cwY = PHASES[i] === 0 ? -0.62 : 0.62   // 平衡重在曲柄销对侧
    for (const dx of [-0.36, 0.36]) {
      const web = new THREE.Mesh(webGeo, webMat)
      web.position.set(cylX(i) + dx, 0, 0)
      crank.add(web)
      const cw = new THREE.Mesh(cwGeo, webMat)
      cw.position.set(cylX(i) + dx, cwY, 0)
      crank.add(cw)
    }
    // 连杆轴颈：按相位预置在局部坐标（0 或 π）
    crank.add(shaftAlongX(0.16, 0.58, journalMat, cylX(i), CRANK_R * Math.cos(PHASES[i]), CRANK_R * Math.sin(PHASES[i])))
  }

  // 前端皮带轮
  const pulley = new THREE.Mesh(new THREE.CylinderGeometry(0.48, 0.48, 0.14, 28), matDarkSteel())
  pulley.rotation.z = Math.PI / 2
  pulley.position.x = -3.35
  crank.add(pulley)
  const pulleyRing = new THREE.Mesh(new THREE.TorusGeometry(0.4, 0.035, 10, 32), matAccent())
  pulleyRing.rotation.y = Math.PI / 2
  pulleyRing.position.x = -3.35
  crank.add(pulleyRing)

  // 飞轮（放在独立 holder 内，拆解时沿 X 外移；随曲轴旋转）
  const flywheelHolder = new THREE.Group()
  flywheelHolder.position.x = 3.3
  const flywheelGroup = new THREE.Group()
  const flyDisc = new THREE.Mesh(new THREE.CylinderGeometry(1.05, 1.05, 0.16, 40), matSteel())
  flyDisc.rotation.z = Math.PI / 2
  const flyGear = new THREE.Mesh(new THREE.TorusGeometry(1.05, 0.055, 10, 48), matDarkSteel())
  flyGear.rotation.y = Math.PI / 2
  const flyNotch = new THREE.Mesh(new THREE.BoxGeometry(0.2, 0.12, 0.12), matAccent())
  flyNotch.position.set(0.09, 0.95, 0)   // 旋转标记：让转动肉眼可见
  flywheelGroup.add(flyDisc, flyGear, flyNotch)
  flywheelHolder.add(flywheelGroup)
  crank.add(flywheelHolder)

  root.add(crankWrap)
  registerPart({
    key: 'crank', name: '曲轴', group: crank,
    qc: '主轴颈/连杆轴颈圆度 ≤0.01mm、动平衡 ≤5 g·cm、磁粉探伤'
  })
  registerPart({
    key: 'flywheel', name: '飞轮', group: flywheelGroup,
    qc: '端面跳动 ≤0.05mm、静平衡、齿圈齿形检测'
  })

  // ==================== 活塞 ×4（组原点 = 活塞销中心） ====================
  const pistonBodyGeo = new THREE.CylinderGeometry(PISTON_R, PISTON_R * 0.97, 0.72, 32)
  const ringGeo = new THREE.TorusGeometry(PISTON_R, 0.022, 10, 36)
  const pistons = []
  for (let i = 0; i < CYL_COUNT; i++) {
    const g = new THREE.Group()
    const alu = matAlu()
    const dark = matDarkSteel()

    const body = new THREE.Mesh(pistonBodyGeo, alu)
    body.position.y = 0.05                       // 裙部略长于顶面
    const ring1 = new THREE.Mesh(ringGeo, dark)
    ring1.rotation.x = Math.PI / 2
    ring1.position.y = 0.34
    const ring2 = new THREE.Mesh(ringGeo, dark)
    ring2.rotation.x = Math.PI / 2
    ring2.position.y = 0.26
    const pin = shaftAlongX(0.1, 0.5, dark, 0, 0, 0)  // 活塞销（沿 X 轴）

    g.add(body, ring1, ring2, pin)
    root.add(g)
    pistons.push(g)
    registerPart({
      key: `piston${i}`, name: `活塞 ${'①②③④'[i]}`, group: g,
      qc: '裙部直径公差 ±0.01mm、环槽宽度与跳动、销孔同轴度'
    })
  }

  // ==================== 连杆 ×4（组原点 = 曲柄销中心，沿 +Y 伸向活塞销） ====================
  const rodShaftGeo = new THREE.BoxGeometry(0.16, ROD_L - 0.55, 0.24)
  const bigEndGeo = new THREE.TorusGeometry(0.26, 0.09, 12, 28)
  const smallEndGeo = new THREE.TorusGeometry(0.13, 0.055, 10, 22)
  const rods = []
  for (let i = 0; i < CYL_COUNT; i++) {
    const g = new THREE.Group()
    const steel = matSteel()

    const shaft = new THREE.Mesh(rodShaftGeo, steel)
    shaft.position.y = ROD_L / 2
    const bigEnd = new THREE.Mesh(bigEndGeo, steel)
    bigEnd.rotation.y = Math.PI / 2             // 孔轴线沿 X，套在连杆轴颈上
    const smallEnd = new THREE.Mesh(smallEndGeo, steel)
    smallEnd.rotation.y = Math.PI / 2
    smallEnd.position.y = ROD_L

    g.add(shaft, bigEnd, smallEnd)
    root.add(g)
    rods.push(g)
    registerPart({
      key: `rod${i}`, name: `连杆 ${'①②③④'[i]}`, group: g,
      qc: '大小头孔平行度 ≤0.04/100mm、连杆螺栓扭矩（扭矩+角度法）'
    })
  }

  // ==================== 燃烧闪光（不参与拾取，拆解时淡出） ====================
  const flameGeo = new THREE.SphereGeometry(0.3, 16, 12)
  const flames = []
  for (let i = 0; i < CYL_COUNT; i++) {
    const mat = new THREE.MeshBasicMaterial({
      color: 0xffa63d, transparent: true, opacity: 0,
      blending: THREE.AdditiveBlending, depthWrite: false
    })
    const flame = new THREE.Mesh(flameGeo, mat)
    flame.position.set(cylX(i), SLEEVE_TOP - 0.25, 0)
    root.add(flame)
    flames.push({ mesh: flame, mat })
  }

  // ==================== 零件标注锚点（挂在 root 下，避免随曲轴旋转） ====================
  function makeAnchor() {
    const a = new THREE.Object3D()
    root.add(a)
    return a
  }
  const labels = [
    { text: '气缸盖', anchor: makeAnchor() },
    { text: '气缸体', anchor: makeAnchor() },
    { text: '曲轴', anchor: makeAnchor() },
    { text: '飞轮', anchor: makeAnchor() },
    { text: '活塞 ×4', anchor: makeAnchor() },
    { text: '连杆 ×4', anchor: makeAnchor() }
  ]

  // 记录每个零件材质的高亮基线（用于取消悬停时恢复）
  parts.forEach((p) => {
    const seen = new Set()
    p.meshes.forEach((m) => {
      if (!seen.has(m.material)) {
        seen.add(m.material)
        m.material.userData.baseEmissive = m.material.emissive.getHex()
        m.material.userData.baseEmissiveIntensity = m.material.emissiveIntensity
      }
    })
  })

  // ==================== 每帧更新：运动学解算 + 拆解插值 + 点火闪光 ====================
  /**
   * @param {number} theta 曲轴转角（弧度）
   * @param {number} f     拆解系数 0~1
   */
  function update(theta, f) {
    // 曲轴整体下沉 + 旋转；飞轮外移；整机抬升
    crankWrap.position.y = EXPLODE.crank * f
    flywheelHolder.position.x = 3.3 + EXPLODE.flywheel * f
    root.position.y = EXPLODE.lift * f
    crank.rotation.x = theta
    headGroup.position.y = EXPLODE.head * f
    blockGroup.position.y = EXPLODE.block * f

    for (let i = 0; i < CYL_COUNT; i++) {
      const th = theta + PHASES[i]
      const s = Math.sin(th)
      const c = Math.cos(th)
      const pinY = CRANK_R * c               // 曲柄销（未含拆解偏移）
      const pinZ = CRANK_R * s
      const pistonY = pinY + Math.sqrt(ROD_L * ROD_L - pinZ * pinZ)   // 活塞销高度

      // 活塞：运动学位置 + 拆解上移
      pistons[i].position.set(cylX(i), pistonY + EXPLODE.piston * f, 0)

      // 连杆：跟随曲柄销（含曲轴下沉），姿态按运动学解算，保证未拆解时严格连接
      rods[i].position.set(cylX(i), pinY + EXPLODE.crank * f, pinZ)
      const dy = Math.sqrt(ROD_L * ROD_L - pinZ * pinZ)   // 活塞销相对曲柄销的 Y 距离
      rods[i].rotation.x = Math.atan2(-pinZ, dy)

      // 点火闪光：四冲程 720° 循环，按 1-3-4-2 每缸隔 180°
      const cycle = ((theta % (Math.PI * 4)) + Math.PI * 4) % (Math.PI * 4)
      const fireAngle = FIRE_ORDER.indexOf(i) * Math.PI
      let diff = Math.abs(cycle - fireAngle)
      diff = Math.min(diff, Math.PI * 4 - diff)
      const intensity = Math.exp(-Math.pow(diff / 0.38, 2))
      const vis = 1 - f                                  // 拆解后火焰淡出
      flames[i].mat.opacity = 0.85 * intensity * vis
      flames[i].mesh.scale.setScalar(0.5 + 0.9 * intensity)
      plugHexMats[i].emissiveIntensity = 2.2 * intensity * vis
    }

    // 标注锚点跟随各自零件（挂在 root 下，不随旋转）
    labels[0].anchor.position.set(-2.55, 3.2 + EXPLODE.head * f, 1.15)          // 气缸盖
    labels[1].anchor.position.set(2.6, -0.15 + EXPLODE.block * f, 1.15)         // 气缸体
    labels[2].anchor.position.set(0.7, -0.8 + EXPLODE.crank * f, 1.35)          // 曲轴
    labels[3].anchor.position.set(3.3 + EXPLODE.flywheel * f, EXPLODE.crank * f, 1.4)  // 飞轮
    labels[4].anchor.position.set(cylX(0), 2.4 + EXPLODE.piston * f, 0.95)      // 活塞
    labels[5].anchor.position.set(cylX(0), 1.15 + EXPLODE.crank * f * 0.4, 0.9) // 连杆
  }

  // ==================== 资源释放 ====================
  function dispose() {
    root.traverse((o) => {
      if (o.isMesh) {
        o.geometry.dispose()
        const mats = Array.isArray(o.material) ? o.material : [o.material]
        mats.forEach((m) => m.dispose())
      }
    })
  }

  return { root, parts, pickMeshes, labels, update, dispose }
}

// 相机初始建议（引擎装配态整体尺寸约 7.3 × 5.4 × 2.2）
export const ENGINE_CAMERA = {
  position: [5.6, 4.2, 8.8],
  target: [0, 1.5, 0]
}
