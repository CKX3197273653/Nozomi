package org.mate.mate10.agent.qc;


import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

//质检根因分析 Agent接口
public interface QcAnalysisAgent {
    // 提示词正文在 resources/prompts/qc-agent.md，改它不需要重新编译 Java。
    // 四个 ## 标题是 ReportMemoryServiceImpl.extractSection 的硬依赖，不要改名。
    // 数值底线（字面/禁换算/禁串项）与 app.chat.system-prompt 保持同一套标准。
    // 路径带前导 /：getResourceText 是「先相对本包、找不到才回退 classpath 根」，
    // 不带 / 会先去 org/mate/mate10/agent/qc/prompts/ 找，同名文件会遮蔽。
    @SystemMessage(fromResource = "/prompts/qc-agent.md")
    String analyze(@V("history") String history, @UserMessage String question);

}