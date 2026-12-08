package org.mate.mate10.service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.BizException;
import org.mate.mate10.common.ResultCode;
import org.mate.mate10.dto.EmployeeImportResult;
import org.mate.mate10.entity.SysEmployee;
import org.mate.mate10.entity.SysUser;
import org.mate.mate10.mapper.SysEmployeeMapper;
import org.mate.mate10.service.SysEmployeeService;
import org.mate.mate10.service.SysUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
public class SysEmployeeServiceImpl implements SysEmployeeService {

    // 单次导入上限：1000 条 ≈ 一条 SQL 80KB，远小于 MySQL 默认 max_allowed_packet(4MB)
    private static final int MAX_IMPORT = 1000;
    // 分页上限：防止 pageSize=999999 被当成导出用
    private static final int MAX_PAGE_SIZE = 100;

    @Autowired
    private SysEmployeeMapper sysEmployeeMapper;
    @Autowired
    private SysUserService sysUserService;

    @Override
    public Page<SysEmployee> page(int pageNum, int pageSize, String keyword, Integer registered) {
        int safeNum = Math.max(pageNum, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<SysEmployee> page = new Page<>(safeNum, safeSize);
        LambdaQueryWrapper<SysEmployee> w = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            // 必须用 and(...) 把 or 包进括号，否则会串成
            // (emp_no like ? OR name like ? AND registered = ?) —— registered 会被 or 吃掉
            w.and(q -> q.like(SysEmployee::getEmpNo, k).or().like(SysEmployee::getName, k));
        }
        if (registered != null) {
            w.eq(SysEmployee::getRegistered, registered);
        }
        w.orderByAsc(SysEmployee::getEmpNo);
        return sysEmployeeMapper.selectPage(page, w);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmployeeImportResult importBatch(List<SysEmployee> list) {
        if (list == null || list.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "导入列表不能为空");
        }
        if (list.size() > MAX_IMPORT) {
            throw new BizException(ResultCode.BAD_REQUEST, "单次最多导入 " + MAX_IMPORT + " 条");
        }
        // ① 整体校验（A 方案：一条不合法就整批拒绝），但把所有问题【一次报完】
        List<String> errors = new ArrayList<>();
        for (SysEmployee e : list) {
            if (e == null || !StringUtils.hasText(e.getEmpNo())) {
                errors.add("(空工号): 工号不能为空");
                continue;
            }
            e.setEmpNo(e.getEmpNo().trim());
            // INSERT IGNORE 会把超长字段【静默截断】（普通 INSERT 在严格模式下才报错）
            // → 宁可这里 400，也不让数据被悄悄改短
            if (e.getEmpNo().length() > 32) {
                errors.add(e.getEmpNo() + ": 工号超长（≤32）");
            }
            if (e.getName() != null && e.getName().length() > 64) {
                errors.add(e.getEmpNo() + ": 姓名超长（≤64）");
            }
            if (e.getDepartment() != null && e.getDepartment().length() > 64) {
                errors.add(e.getEmpNo() + ": 部门超长（≤64）");
            }
        }
        if (!errors.isEmpty()) {
            // 只列前 5 条，避免 1000 条错误把响应体撑爆
            String detail = String.join("；", errors.subList(0, Math.min(5, errors.size())));
            throw new BizException(ResultCode.BAD_REQUEST,
                    errors.size() + " 条数据不合法：" + detail + (errors.size() > 5 ? " 等" : ""));
        }

        // ② 预查已存在的工号 → 只为给出 skippedEmpNos 明细（提示性，不用于对账）
        List<String> nos = list.stream().map(SysEmployee::getEmpNo).toList();
        List<String> existing = sysEmployeeMapper.selectList(
                        new LambdaQueryWrapper<SysEmployee>()
                                .select(SysEmployee::getEmpNo)
                                .in(SysEmployee::getEmpNo, nos))
                .stream().map(SysEmployee::getEmpNo).toList();

        // ③ 插入：返回实际插入行数（已存在的被 INSERT IGNORE 跳过，不计入）
        int inserted = sysEmployeeMapper.insertIgnoreBatch(list);
        int skipped = list.size() - inserted;      // 权威值（以库返回为准）
        log.info("[Roster] 导入 {} 条，插入 {} 条，跳过 {} 条（明细 {} 个）",
                list.size(), inserted, skipped, existing.size());
        return new EmployeeImportResult(list.size(), inserted, skipped, existing);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long release(String empNo, Long operatorId) {
        if (!StringUtils.hasText(empNo)) {
            throw new BizException(ResultCode.BAD_REQUEST, "工号不能为空");
        }
        String no = empNo.trim();
        SysEmployee roster = sysEmployeeMapper.selectOne(
                new LambdaQueryWrapper<SysEmployee>().eq(SysEmployee::getEmpNo, no));
        if (roster == null) {
            throw new BizException(ResultCode.NOT_FOUND, "工号不存在: " + no);
        }
        if (roster.getRegistered() == null || roster.getRegistered() != 1) {
            throw new BizException(ResultCode.CONFLICT, "该工号未被占用，无需回收");
        }
        // 以 sys_user.emp_no 为准（uk_user_emp_no 保证最多一条），名册的 user_id 只作兜底
        SysUser occupant = sysUserService.getByEmpNo(no);
        Long targetId = (occupant != null) ? occupant.getId() : roster.getUserId();
        if (targetId == null) {
            throw new BizException(ResultCode.CONFLICT,
                    "名册标记该工号已占用，但找不到对应用户，请人工核对");
        }
        // 防自伤：管理员回收自己的工号 → 自己立刻被禁用 + 踢下线
        if (targetId.equals(operatorId)) {
            throw new BizException(ResultCode.FORBIDDEN, "不能回收自己占用的工号");
        }
        // ① 先解绑 emp_no —— 否则 uk_user_emp_no 仍占着，下一个人注册直接撞 409
        sysUserService.update(new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getEmpNo, no)
                .set(SysUser::getEmpNo, null));
        // ② 禁用账号：必须走既有入口 —— 它内部还做了 token_version+1 + 清 UserCache
        //    自己写 setStatus(0) 会漏掉这两步 → 该员工手里的 token 还能用 7 天
        if (!sysUserService.disableUser(targetId)) {
            throw new BizException(ResultCode.CONFLICT, "禁用账号失败，该用户可能已被删除");
        }
        // ③ 最后清名册三字段（带 registered=1 条件，并发重复回收时第二次返回 0）
        if (sysEmployeeMapper.release(no) == 0) {
            throw new BizException(ResultCode.CONFLICT, "工号状态已变化，请刷新后重试");
        }
        log.info("[Roster] 回收工号 empNo={} userId={} operator={}", no, targetId, operatorId);
        return targetId;
    }
}