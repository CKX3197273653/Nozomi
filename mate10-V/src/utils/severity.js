// 严重程度显示的唯一来源：中文是当前口径，英文是历史遗留数据，两种都要认
const ALIAS = {
    '合格': 'NONE',    NONE: 'NONE',      NORMAL: 'NONE',
    '轻微': 'MINOR',   MINOR: 'MINOR',    LOW: 'MINOR',
    '一般': 'GENERAL', GENERAL: 'GENERAL', MEDIUM: 'GENERAL', WARNING: 'GENERAL',
    '严重': 'SEVERE',  SEVERE: 'SEVERE',  HIGH: 'SEVERE',
    '致命': 'FATAL',   FATAL: 'FATAL',    CRITICAL: 'FATAL',
}

// el-tag 只有四档 type，靠 effect:'dark'（实心）把「致命」再压深一层 —— 严重/致命业务差别最大，不能同色
const META = {
    NONE:    { text: '合格', type: 'success', effect: 'light', color: '#52c41a' },
    MINOR:   { text: '轻微', type: 'info',    effect: 'light', color: '#4ea1ff' },
    GENERAL: { text: '一般', type: 'warning', effect: 'light', color: '#faad14' },
    SEVERE:  { text: '严重', type: 'danger',  effect: 'light', color: '#ff4d4f' },
    FATAL:   { text: '致命', type: 'danger',  effect: 'dark',  color: '#a8071a' },
}

// 认不出来的值【不冒充合格】：原样显示 + 灰色
export function severityMeta(raw) {
    const key = severityKey(raw)          // ← 原来是 const key = ALIAS[raw]
    return key ? META[key] : { text: raw ?? '-', type: 'info', effect: 'light', color: '#909399' }
}
// 由轻到重的规范顺序：饼图、将来的覆盖下拉都靠它
export const SEVERITY_ORDER = ['NONE', 'MINOR', 'GENERAL', 'SEVERE', 'FATAL']
// 归一：各种写法折成规范键，认不出返回 null（不要默认当「合格」）
export function severityKey(raw) {
    if (raw == null) return null
    const s = String(raw).trim()
    if (Object.hasOwn(ALIAS, s)) return ALIAS[s]
    // 英文别名按大写再查一次：后端 parse/parseExact 都会 toUpperCase，
    // 前端不该因为库里存的是 "warning" 就把英文原样吐到界面上。
    // 中文键 toUpperCase() 后不变，这一步对中文是无副作用的。
    const upper = s.toUpperCase()
    return Object.hasOwn(ALIAS, upper) ? ALIAS[upper] : null
}
