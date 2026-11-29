package org.mate.mate10.service.Impl;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.dto.eval.EvalReport;
import org.mate.mate10.dto.eval.EvalTask;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.mate.mate10.service.EvalTaskService;
import org.mate.mate10.service.RagEvalService;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
public class EvalTaskServiceImpl implements EvalTaskService {
    private static final long KEEP_MS = 30 * 60 * 1000L;
    private static final int  MAX_TASKS = 50;

    private final RagEvalService ragEvalService;
    private final ThreadPoolTaskExecutor evalExecutor;

    private final Map<String, EvalTask> tasks = new ConcurrentHashMap<>();

    //单任务互斥 用CAS , 有任务在跑的时候立刻拒绝并告知,不是让调用方阻塞等锁3分钟
    private final AtomicBoolean running = new AtomicBoolean(false);
    public EvalTaskServiceImpl(RagEvalService ragEvalService,
                               @Qualifier("evalExecutor") ThreadPoolTaskExecutor evalExecutor) {
        this.ragEvalService = ragEvalService;
        this.evalExecutor = evalExecutor;
    }
    @Override
    public EvalTask submit() throws IOException {
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("已有评测任务在执行，请等待其完成后再提交");
        }

        String taskId = UUID.randomUUID().toString().replace("-", "");
        EvalTask task = new EvalTask(taskId);

        // 先拿总题数：读一个 25 条的 JSON 是毫秒级，同步做掉比异步简单
        try {
            task.setTotal(ragEvalService.caseCount());
        } catch (IOException e) {
            running.set(false);          // 拿不到题数必须放开锁，否则之后再也不能提交
            throw e;
        }

        tasks.put(taskId, task);
        cleanupIfNeeded();

        try {
            evalExecutor.execute(() -> runTask(task));
        } catch (RuntimeException e) {
            // 线程池拒绝：任务根本没跑起来，状态和锁都必须回滚
            task.setStatus(EvalTask.FAILED);
            task.setError("任务提交失败：" + e.getMessage());
            task.setFinishedAt(System.currentTimeMillis());
            running.set(false);
            log.error("[Eval] 任务提交失败 taskId={}", taskId, e);
            throw e;
        }

        log.info("[Eval] 任务已提交 taskId={} total={}", taskId, task.getTotal());
        return task;
    }
    @Override
    public EvalTask get(String taskId) {
        cleanupIfNeeded();
        return tasks.get(taskId);
    }

    private void runTask(EvalTask task) {
        task.setStatus(EvalTask.RUNNING);
        task.setStartedAt(System.currentTimeMillis());
        log.info("[Eval] 任务开始 taskId={}", task.getTaskId());
        try {
            EvalReport report = ragEvalService.run((done, total) -> task.setDone(done));
            task.setReport(report);
            task.setStatus(EvalTask.SUCCESS);
            log.info("[Eval] 任务完成 taskId={} {}/{} 耗时 {} ms",
                    task.getTaskId(), report.getHits(), report.getTotal(),
                    System.currentTimeMillis() - task.getStartedAt());
        } catch (Exception e) {
            task.setStatus(EvalTask.FAILED);
            task.setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            log.error("[Eval] 任务失败 taskId={}", task.getTaskId(), e);
        } finally {
            // 无论成败都要放开锁，否则之后再也不能提交新一轮
            task.setFinishedAt(System.currentTimeMillis());
            running.set(false);
        }
    }

    // 只在任务数超上限时才真扫，避免每次 get 都遍历
    private void cleanupIfNeeded() {
        if (tasks.size() <= MAX_TASKS) {
            return;
        }
        long now = System.currentTimeMillis();
        tasks.entrySet().removeIf(e -> {
            EvalTask t = e.getValue();
            return t.getFinishedAt() > 0 && now - t.getFinishedAt() > KEEP_MS;
        });
    }
    @Override
    public EvalReport runSync() throws IOException {
        // 与 submit() 共享 running —— 同步/异步是同一件物理事情，
        // 只保护一个入口等于没保护（之前 exec-4 + exec-6 并发就是这么漏的）
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("已有评测任务在执行，请等待其完成后再提交");
        }
        long t0 = System.currentTimeMillis();
        try {
            EvalReport report = ragEvalService.run(null);
            log.info("[Eval] 同步评测完成 {}/{} 耗时 {} ms",
                    report.getHits(), report.getTotal(), System.currentTimeMillis() - t0);
            return report;
        } finally {
            // 异常也必须放开：跑 3 分钟的接口一旦漏放，此后所有入口永久 409
            running.set(false);
        }
    }

}
