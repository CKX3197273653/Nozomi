package org.mate.mate10.controller.qc;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.Result;
import org.mate.mate10.entity.qc.QcDeadLetter;
import org.mate.mate10.service.qc.QcDeadLetterService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 死信查询（#17）。
 *
 * <p>只读 —— 重投/忽略按当前判断不做（DLT 消息 123 天 1 条，加重投是给自己造维护负担）。
 * 真需要"救活卡住的报告"，用 POST /api/qc/report/{id}/reanalyze 更通用。
 *
 * <p>查询条件组装与分页参数夹逼已下沉到 {@link QcDeadLetterService}，
 * 本类只负责鉴权、接参、包 Result。
 */
@Slf4j
@RestController
@RequestMapping("/api/qc/dlq")
public class QcDlqController {

    @Autowired
    private QcDeadLetterService qcDeadLetterService;

    /**
     * 死信分页列表。按 id 倒序 —— 最新失败的在最上面。
     *
     * @param status 可选：PENDING / IGNORED / REPLAYED
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Page<QcDeadLetter>> list(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String status) {

        return Result.success(qcDeadLetterService.list(status, page, size));
    }
}
