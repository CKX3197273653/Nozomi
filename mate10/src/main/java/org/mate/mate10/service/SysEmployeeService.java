package org.mate.mate10.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.mate.mate10.dto.EmployeeImportResult;
import org.mate.mate10.entity.SysEmployee;

import java.util.List;

public interface SysEmployeeService {

    // 分页查名册：keyword 同时匹配工号与姓名；registered 可选 0/1（null = 不过滤）
    Page<SysEmployee> page(int pageNum, int pageSize, String keyword, Integer registered);

    // 幂等批量导入：已存在的工号跳过，不覆盖占用状态
    EmployeeImportResult importBatch(List<SysEmployee> list);

    // 回收工号（解绑 emp_no）+ 禁用账号（status=0 + 踢下线），同一事务
    // operatorId：操作人，用于拦「回收自己的工号」
    Long release(String empNo, Long operatorId);
}