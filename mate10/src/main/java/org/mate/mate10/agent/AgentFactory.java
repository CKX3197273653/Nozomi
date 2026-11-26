package org.mate.mate10.agent;

import org.mate.mate10.agent.qc.QcAnalysisAgent;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

//每次请求创建一个agent实例
//工具执行要把轨迹事件推给本次请求的前端连接 用闭包捕获emitter
@FunctionalInterface
public interface AgentFactory {

    QcAnalysisAgent create(SseEmitter emitter);
}
