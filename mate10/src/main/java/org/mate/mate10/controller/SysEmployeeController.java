package org.mate.mate10.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.mate.mate10.common.CurrentUserProvider;
import org.mate.mate10.common.Result;
import org.mate.mate10.dto.EmployeeImportResult;
import org.mate.mate10.entity.SysEmployee;
import org.mate.mate10.service.SysEmployeeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// 工号名册管理：3 个接口全部 ADMIN（含真实姓名 + 部门，属管理数据）
@RestController
@RequestMapping("/api/employee")
public class SysEmployeeController {

    @Autowired
    private SysEmployeeService sysEmployeeService;
    @Autowired
    private CurrentUserProvider currentUser;

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/page")
    public Result<Page<SysEmployee>> page(@RequestParam(defaultValue = "1") int pageNum,
                                          @RequestParam(defaultValue = "10") int pageSize,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) Integer registered) {
        return Result.success(sysEmployeeService.page(pageNum, pageSize, keyword, registered));
    }

    // 前端把 CSV / Excel 解析成数组后提交
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/import")
    public Result<EmployeeImportResult> importBatch(@RequestBody List<SysEmployee> list) {
        return Result.success(sysEmployeeService.importBatch(list));
    }

    // PUT /api/employee/release/E10010 —— 解绑工号 + 禁用该账号（同一事务）
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/release/{empNo}")
    public Result<Long> release(@PathVariable String empNo) {
        return Result.success(sysEmployeeService.release(empNo, currentUser.userIdOrNull()));
    }
}