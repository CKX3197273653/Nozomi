package org.mate.mate10.dto.eval;

import lombok.Data;

//评测任务快照 worker线程写,HTTP线程读
@Data
public class EvalTask {

    public static final String PENDING = "PENDING";
    public static final String RUNNING = "RUNNING";
    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED  = "FAILED";

    private String taskId;

    //worker 线程改这几个字段，HTTP 线程在另一个线程读
    // 不加 volatile 可能永远读到旧值（状态卡在 RUNNING 不动），而且很难复现
    private volatile String status;
    private volatile int total;
    private volatile int done;
    private volatile EvalReport report;
    private volatile String error;

    private long createdAt;
    private volatile long startedAt;
    private volatile long finishedAt;

    public EvalTask(String taskId) {
        this.taskId = taskId;
        this.status = PENDING;
        this.createdAt = System.currentTimeMillis();
    }
}