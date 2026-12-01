// 角色显示映射：全系统只有两档，不做字典表/字典接口
// （真需要扩展时再升级成后端字典，现在为两个值建一套体系是过度设计）
const ROLE_TEXT = {
  1: '管理员',
  2: '普通用户'
}

// 注意：数据库列名是 role，但接口返回的 JSON 字段是 userRole（实体字段名）
export function roleText(code) {
  // ?? 兜底：库里出现脏值（比如 3）时显示「未知角色(3)」而不是一片空白，
  // 排查时一眼能看出是数据问题
  return ROLE_TEXT[Number(code)] ?? `未知角色(${code})`
}

export default ROLE_TEXT