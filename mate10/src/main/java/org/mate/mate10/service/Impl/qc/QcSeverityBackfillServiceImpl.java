package org.mate.mate10.service.Impl.qc;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.qc.QcSeverityChangeType;
import org.mate.mate10.entity.qc.QcReport;
import org.mate.mate10.mapper.qc.QcReportMapper;
import org.mate.mate10.service.qc.QcSeverityBackfillService;
import org.mate.mate10.service.qc.QcSeverityGradingService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
/*
 * 全量回填：只做「找 id + 逐个调 + 汇总」，判定逻辑一行都没有（尺子只在 QcSeverityRules）。
 *   注意类上【没有】@Transactional —— 这是故意的：一份一个事务，由 recompute 自己开。
 * */
public class QcSeverityBackfillServiceImpl implements QcSeverityBackfillService {

    private final QcReportMapper qcReportMapper;
    // 必须注入【接口】：循环里调它才会跨代理，@Transactional / @EvictQcCache 才生效
    private final QcSeverityGradingService gradingService;

    @Override
    public RecalcAllResult recomputeAll(String operator, boolean dryRun) {
        long start = System.currentTimeMillis();

        // 只取 id：受 @TableLogic 过滤，归档报告天然排除
        List<Long> ids = qcReportMapper.selectList(
                        new LambdaQueryWrapper<QcReport>().select(QcReport::getId))
                .stream().map(QcReport::getId).toList();

        int changed = 0, unchanged = 0, overridden = 0, written = 0;
        List<Failure> failed = new ArrayList<>();
        List<Change> changes = new ArrayList<>();

        for (Long id : ids) {
            try {
                // 预演走 preview（不写库）；真跑走 recompute（跨代理 → 一份一个事务）
                QcSeverityGradingService.RecalcResult r = dryRun
                        ? gradingService.preview(id)
                        : gradingService.recompute(id, operator, QcSeverityChangeType.BACKFILL);

                if (r == null) {              // 扫描之后被删/归档
                    failed.add(new Failure(id, "不存在或已归档"));
                } else {
                    if (r.written()) written++;   // 技术维度:与等级变没变无关,只看有没有真写库
                    if (r.overridden()) {         // 人优先：机器列刷新，最终列不动
                        overridden++;
                    } else if (r.changed()) {
                        changed++;
                        if (dryRun) {             // 预演没有审计行，清单只能靠返回值
                            changes.add(new Change(
                                    id, r.oldSeverity(), r.newSeverity(), r.ruleCode()));
                        }
                    } else {
                        unchanged++;
                    }
                }
            } catch (Exception e) {
                // 单份失败不带走整批：记下来，继续下一份
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                failed.add(new Failure(id, reason));
                log.warn("[Severity] 回填单份失败 reportId={} 原因={}", id, reason, e);
            }
        }

        RecalcAllResult result = new RecalcAllResult(ids.size(), changed, unchanged,
                overridden, written, failed, changes, dryRun);
        log.info("[Severity] {}完成 扫描={} 变化={} 未变={} 已覆盖={} 落库={} 失败={} 耗时={}ms 操作人={}",
                dryRun ? "预演" : "回填", result.scanned(), changed, unchanged, overridden,
                written, failed.size(), System.currentTimeMillis() - start, operator);
        return result;
    }
}