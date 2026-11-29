package org.mate.mate10.service;

import org.mate.mate10.dto.eval.EvalReport;
import org.mate.mate10.dto.eval.EvalTask;

import java.io.IOException;

public interface EvalTaskService {
    //提交评测 同一时刻 只允许一个任务在跑
    EvalTask submit() throws IOException;

    //按taskId 查任务快照
    EvalTask get(String taskId);

    //和submit共用一把锁 : 任意入口在跑,另一个入口被拒 不存在排队现象
    EvalReport runSync() throws IOException;
}
